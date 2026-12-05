package com.radiomii.service

import com.radiomii.domain.model.Station
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrackRecorderTest {

    private val recorded = mutableListOf<TrackCandidate>()
    private val station = Station(stationuuid = "s1", name = "Station")

    private fun TestScope.recorder() = TrackRecorder(scope = this, record = { recorded += it })

    private fun song(title: String, artist: String = "Artist") = TrackCandidate(station, artist, title)

    @Test
    fun `a song is recorded after the minimum play time`() = runTest {
        recorder().update(song("A"))
        advanceTimeBy(MIN_TRACK_PLAY_MS - 1)
        runCurrent()
        assertEquals(0, recorded.size)
        advanceUntilIdle()
        assertEquals(listOf("A"), recorded.map { it.title })
    }

    @Test
    fun `zapping through stations records nothing`() = runTest {
        val recorder = recorder()
        recorder.update(song("A"))
        advanceTimeBy(10_000)
        recorder.update(song("B"))
        advanceTimeBy(10_000)
        recorder.update(null)
        advanceUntilIdle()
        assertEquals(0, recorded.size)
    }

    @Test
    fun `the same song sent again keeps the timer running`() = runTest {
        val recorder = recorder()
        recorder.update(song("A"))
        advanceTimeBy(20_000)
        recorder.update(song("a ", artist = " ARTIST"))
        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(1, recorded.size)
        advanceUntilIdle()
        assertEquals(1, recorded.size)
    }

    @Test
    fun `an interruption restarts the play time`() = runTest {
        val recorder = recorder()
        recorder.update(song("A"))
        advanceTimeBy(20_000)
        recorder.cancel()
        recorder.update(song("A"))
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(0, recorded.size)
        advanceUntilIdle()
        assertEquals(1, recorded.size)
    }
}
