package com.radiomii.service

import com.radiomii.domain.model.Station
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// Minimum uninterrupted play time before a song goes into the history.
const val MIN_TRACK_PLAY_MS = 30_000L

// A song that is playing right now and passed the TrackFilter.
data class TrackCandidate(val station: Station, val artist: String, val title: String) {
    internal val key: String =
        listOf(station.stationuuid, artist.trim(), title.trim()).joinToString("\u0000").lowercase(Locale.ROOT)
}

// Records a song once it has played for MIN_TRACK_PLAY_MS without interruption. Runs in the
// player service, so that it also works with the screen off.
class TrackRecorder(
    private val scope: CoroutineScope,
    private val record: suspend (TrackCandidate) -> Unit,
    private val minPlayMs: Long = MIN_TRACK_PLAY_MS,
) {
    private var currentKey: String? = null
    private var job: Job? = null

    /**
     * Called whenever the song, the station or the playing state changes. Null means nothing
     * recordable is playing: stopped, news, an ad or no metadata. A change restarts the wait;
     * the same song again keeps it running.
     */
    fun update(candidate: TrackCandidate?) {
        if (candidate?.key == currentKey) return
        job?.cancel()
        job = null
        currentKey = candidate?.key
        if (candidate == null) return
        job = scope.launch {
            delay(minPlayMs)
            record(candidate)
        }
    }

    fun cancel() = update(null)
}
