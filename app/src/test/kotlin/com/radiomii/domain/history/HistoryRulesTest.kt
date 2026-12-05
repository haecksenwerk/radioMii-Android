package com.radiomii.domain.history

import com.radiomii.domain.model.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryRulesTest {

    private fun entry(
        id: String,
        playedAt: Long,
        starred: Boolean = false,
        station: String = "s1",
        artist: String = "Artist $id",
        title: String = "Title $id",
    ) = HistoryEntry(
        id = id, artist = artist, title = title, stationUuid = station,
        stationName = "Station", playedAt = playedAt, starred = starred,
    )

    // Newest first, as stored.
    private fun entries(count: Int, starred: Set<Int> = emptySet()) =
        (count downTo 1).map { entry("e$it", playedAt = it * 1000L, starred = it in starred) }

    @Test
    fun `limit keeps the newest unstarred entries`() {
        val result = applyHistoryLimit(entries(5), limit = 3)
        assertEquals(listOf("e5", "e4", "e3"), result.map { it.id })
    }

    @Test
    fun `starred entries do not count and are always kept`() {
        // e1 and e2 are the oldest but starred.
        val result = applyHistoryLimit(entries(6, starred = setOf(1, 2)), limit = 3)
        assertEquals(listOf("e6", "e5", "e4", "e2", "e1"), result.map { it.id })
    }

    @Test
    fun `history within the limit is unchanged`() {
        val list = entries(3)
        assertEquals(list, applyHistoryLimit(list, limit = 20))
    }

    @Test
    fun `lowering the limit trims the oldest unstarred entries`() {
        val list = entries(200, starred = setOf(10))
        val result = applyHistoryLimit(list, limit = 20)
        assertEquals(21, result.size)
        assertEquals("e200", result.first().id)
        assertEquals("e181", result[19].id)
        assertEquals("e10", result.last().id)
    }

    @Test
    fun `a limit of zero keeps only starred entries`() {
        val result = applyHistoryLimit(entries(4, starred = setOf(3)), limit = 0)
        assertEquals(listOf("e3"), result.map { it.id })
    }

    @Test
    fun `the station's latest song is found regardless of case`() {
        val list = listOf(entry("a", playedAt = 1_000, artist = "Daft Punk", title = "One More Time"))
        val found = findRecentEntry(list, "s1", " daft punk ", "ONE MORE TIME", now = 2_000)
        assertEquals("a", found?.id)
    }

    @Test
    fun `an older song of the station is not a duplicate`() {
        val list = listOf(
            entry("b", playedAt = 2_000, artist = "B", title = "Second"),
            entry("a", playedAt = 1_000, artist = "A", title = "First"),
        )
        assertNull(findRecentEntry(list, "s1", "A", "First", now = 3_000))
    }

    @Test
    fun `other stations do not hide the station's latest song`() {
        val list = listOf(
            entry("x", playedAt = 2_000, station = "s2", artist = "X", title = "Other"),
            entry("a", playedAt = 1_000, artist = "A", title = "First"),
        )
        assertEquals("a", findRecentEntry(list, "s1", "A", "First", now = 3_000)?.id)
        assertNull(findRecentEntry(list, "s2", "A", "First", now = 3_000))
    }

    @Test
    fun `the same song after the window is a new entry`() {
        val list = listOf(entry("a", playedAt = 0, artist = "A", title = "First"))
        assertNull(findRecentEntry(list, "s1", "A", "First", now = DUPLICATE_WINDOW_MS + 1))
    }

    @Test
    fun `insertByTime keeps the order newest first`() {
        val list = listOf(entry("c", 3_000), entry("a", 1_000))
        val result = insertByTime(list, entry("b", 2_000))
        assertEquals(listOf("c", "b", "a"), result.map { it.id })
        assertEquals(listOf("d", "c", "a"), insertByTime(list, entry("d", 4_000)).map { it.id })
        assertEquals(listOf("c", "a", "z"), insertByTime(list, entry("z", 0)).map { it.id })
    }
}
