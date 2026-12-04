package com.radiomii.service

import com.radiomii.domain.model.AppSettings
import com.radiomii.domain.model.ScheduledNews
import com.radiomii.domain.model.Station
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val UNTIL_NEXT_MS = 60_000L
private const val NEWS_MINUTES = 5

@OptIn(ExperimentalCoroutinesApi::class)
class NewsSchedulerTest {

    private val music = Station(stationuuid = "music", name = "Music")
    private val news = Station(stationuuid = "news", name = "News")

    private val settings = MutableStateFlow(
        AppSettings(
            scheduledNews = ScheduledNews(
                enabled = true,
                stationId = news.stationuuid,
                durationMinutes = NEWS_MINUTES,
            )
        )
    )
    private val isPlayingNews = MutableStateFlow(false)
    private var current: Station? = music
    private var playing = true
    private val switches = mutableListOf<String>()

    // The scheduler runs in the test's background scope, so that its endless collect doesn't
    // keep runTest from finishing.
    private fun TestScope.scheduler() = NewsScheduler(
        scope = backgroundScope,
        settings = settings,
        favorites = MutableStateFlow(listOf(music, news)),
        isPlayingNews = isPlayingNews,
        currentStation = { current },
        isPlaying = { playing },
        switchTo = { current = it; switches += it.stationuuid },
        timeUntilNext = { UNTIL_NEXT_MS },
    ).also { runCurrent() }

    @Test
    fun `switches to the news and back after the duration`() = runTest {
        scheduler()

        advanceTimeBy(UNTIL_NEXT_MS + 1)
        assertEquals(listOf("news"), switches)
        assertTrue(isPlayingNews.value)

        advanceTimeBy(NEWS_MINUTES * 60_000L)
        assertEquals(listOf("news", "music"), switches)
        assertFalse(isPlayingNews.value)
    }

    @Test
    fun `does not start playback when stopped`() = runTest {
        playing = false
        scheduler()

        advanceTimeBy(UNTIL_NEXT_MS + 1)

        assertTrue(switches.isEmpty())
        assertFalse(isPlayingNews.value)
    }

    @Test
    fun `skip returns to the previous station right away`() = runTest {
        val scheduler = scheduler()
        advanceTimeBy(UNTIL_NEXT_MS + 1)

        scheduler.skipCurrentNews()
        runCurrent()

        assertEquals(listOf("news", "music"), switches)
        assertFalse(isPlayingNews.value)
    }

    @Test
    fun `a user action ends news mode without switching back`() = runTest {
        val scheduler = scheduler()
        advanceTimeBy(UNTIL_NEXT_MS + 1)

        scheduler.cancelNewsMode()
        advanceTimeBy(NEWS_MINUTES * 60_000L)

        assertEquals(listOf("news"), switches)
        assertFalse(isPlayingNews.value)
    }

    @Test
    fun `disabling the schedule cancels it`() = runTest {
        scheduler()

        settings.value = AppSettings()
        advanceTimeBy(UNTIL_NEXT_MS + 1)

        assertTrue(switches.isEmpty())
    }
}
