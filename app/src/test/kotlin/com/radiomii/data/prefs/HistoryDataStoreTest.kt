package com.radiomii.data.prefs

import androidx.datastore.core.DataStoreFactory
import com.radiomii.domain.model.HistoryEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryDataStoreTest {

    private lateinit var testScope: TestScope
    private lateinit var tempFile: File
    private lateinit var store: HistoryDataStore

    private fun entry(
        id: String,
        playedAt: Long,
        title: String = "Title $id",
        starred: Boolean = false,
        station: String = "s1",
    ) = HistoryEntry(
        id = id, artist = "Artist", title = title, stationUuid = station,
        stationName = "Station", playedAt = playedAt, starred = starred,
    )

    @Before
    fun setUp() {
        testScope = TestScope(UnconfinedTestDispatcher())
        tempFile = File.createTempFile("history_test_", ".json").also {
            it.delete()
            it.deleteOnExit()
        }
        store = HistoryDataStore(
            DataStoreFactory.create(
                serializer = HistorySerializer,
                scope = testScope.backgroundScope,
                produceFile = { tempFile },
            )
        )
    }

    @After
    fun tearDown() {
        tempFile.delete()
    }

    private suspend fun ids() = store.entriesFlow.first().map { it.id }

    @Test
    fun `adding beyond the limit drops the oldest unstarred entry`() = testScope.runTest {
        store.add(entry("a", 1_000, starred = true), limit = 2)
        store.add(entry("b", 2_000), limit = 2)
        store.add(entry("c", 3_000), limit = 2)
        store.add(entry("d", 4_000), limit = 2)
        assertEquals(listOf("d", "c", "a"), ids())
    }

    @Test
    fun `the same song twice on a station gives one entry`() = testScope.runTest {
        store.add(entry("a", 1_000, title = "Song"), limit = 20)
        val result = store.add(entry("b", 2_000, title = "Song"), limit = 20)
        assertEquals("a", result.id)
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun `starring a recorded song stars the existing entry`() = testScope.runTest {
        store.add(entry("a", 1_000, title = "Song"), limit = 20)
        store.add(entry("b", 2_000, title = "Song", starred = true), limit = 20)
        val entries = store.entriesFlow.first()
        assertEquals(listOf("a"), entries.map { it.id })
        assertTrue(entries.single().starred)
    }

    @Test
    fun `unstarring applies the limit`() = testScope.runTest {
        store.add(entry("a", 1_000, starred = true), limit = 1)
        store.add(entry("b", 2_000), limit = 1)
        assertEquals(listOf("b", "a"), ids())
        store.setStarred("a", starred = false, limit = 1)
        assertEquals(listOf("b"), ids())
    }

    @Test
    fun `trim shortens the history to a lower limit`() = testScope.runTest {
        (1..5).forEach { store.add(entry("e$it", it * 1_000L), limit = 50) }
        store.trim(limit = 2)
        assertEquals(listOf("e5", "e4"), ids())
    }

    @Test
    fun `restore puts a removed entry back at its place`() = testScope.runTest {
        (1..3).forEach { store.add(entry("e$it", it * 1_000L), limit = 20) }
        val removed = store.entriesFlow.first()[1]
        store.remove(removed.id)
        assertEquals(listOf("e3", "e1"), ids())
        store.restore(removed, limit = 20)
        assertEquals(listOf("e3", "e2", "e1"), ids())
    }

    @Test
    fun `clear keeps starred entries unless everything is deleted`() = testScope.runTest {
        store.add(entry("a", 1_000, starred = true), limit = 20)
        store.add(entry("b", 2_000), limit = 20)
        store.clear(keepStarred = true)
        assertEquals(listOf("a"), ids())
        store.clear(keepStarred = false)
        assertEquals(emptyList<String>(), ids())
    }
}
