package com.radiomii.service

import com.radiomii.domain.model.AppSettings
import com.radiomii.domain.model.NewsInterval
import com.radiomii.domain.model.ScheduledNews
import com.radiomii.domain.model.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Switches to the configured news station at each interval boundary (hour or half-hour),
// then returns to the previous station after durationMinutes (if > 0).
// When showSkipButton is true, the play/stop button is replaced by a skip icon during news.
// Runs in the player service.
class NewsScheduler(
    private val scope: CoroutineScope,
    private val settings: Flow<AppSettings>,
    private val favorites: Flow<List<Station>>,
    private val isPlayingNews: MutableStateFlow<Boolean>,
    private val currentStation: () -> Station?,
    private val isPlaying: () -> Boolean,
    // Switches the player without counting as a user action.
    private val switchTo: (Station) -> Unit,
    private val timeUntilNext: (NewsInterval) -> Long = { msUntilNextInterval(it) },
) {
    private var previousStation: Station? = null

    private var scheduleJob: Job? = null
    private var returnJob: Job? = null

    init {
        scope.launch {
            combine(settings, favorites) { settings, favorites ->
                val news = settings.scheduledNews
                onSettingsChanged(news, favorites.firstOrNull { it.stationuuid == news.stationId })
            }.collect {}
        }
    }

    private fun onSettingsChanged(news: ScheduledNews, newsStation: Station?) {
        if (news.enabled && newsStation != null) {
            reschedule(news)
        } else {
            cancel()
        }
    }

    // Skips the current news segment and returns to the previous station.
    fun skipCurrentNews() {
        if (isPlayingNews.value) {
            returnJob?.cancel()
            returnJob = null
            returnToPrevious()
            scope.launch {
                reschedule(settings.first().scheduledNews)
            }
        }
    }

    // Cancels news mode if the user picks a different station.
    fun cancelNewsMode() {
        if (isPlayingNews.value) {
            returnJob?.cancel()
            returnJob = null
            isPlayingNews.value = false
            previousStation = null
            scope.launch {
                reschedule(settings.first().scheduledNews)
            }
        }
    }

    private fun reschedule(news: ScheduledNews) {
        scheduleJob?.cancel()
        scheduleJob = scope.launch {
            delay(timeUntilNext(news.intervalEnum))
            triggerNewsSwitch(news)
        }
    }

    private fun cancel() {
        scheduleJob?.cancel()
        scheduleJob = null
        returnJob?.cancel()
        returnJob = null
        isPlayingNews.value = false
    }

    private fun triggerNewsSwitch(news: ScheduledNews) {
        val current = currentStation() ?: return

        // Never start playback from a stopped state, regardless of showSkipButton.
        if (current.stationuuid == news.stationId || !isPlaying()) {
            reschedule(news)
            return
        }

        previousStation = current
        isPlayingNews.value = true

        scope.launch {
            favorites.first()
                .firstOrNull { it.stationuuid == news.stationId }
                ?.let { switchTo(it) }
        }

        if (news.durationMinutes > 0) {
            returnJob?.cancel()
            returnJob = scope.launch {
                delay(news.durationMinutes * 60_000L)
                returnToPrevious()
                reschedule(news)
            }
        } else {
            // duration = 0 means play until stopped; still reschedule next cycle
            reschedule(news)
        }
    }

    private fun returnToPrevious() {
        isPlayingNews.value = false
        val prev = previousStation
        previousStation = null
        if (prev != null && isPlaying()) {
            switchTo(prev)
        }
    }
}
