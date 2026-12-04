package com.radiomii.data.player

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import android.content.ComponentName
import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.core.content.ContextCompat
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.domain.model.IcyMetadata
import com.radiomii.domain.model.Station
import com.radiomii.domain.error.GlobalError
import com.radiomii.domain.error.GlobalErrorManager
import com.radiomii.data.remote.NetworkMonitor
import com.radiomii.service.RadioMiiPlayerService
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlayerController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val icyMetadataHolder: IcyMetadataHolder,
    private val networkMonitor: NetworkMonitor,
    private val globalErrorManager: GlobalErrorManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _activeStation = MutableStateFlow<Station?>(null)
    val activeStation: StateFlow<Station?> = _activeStation.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // True while another app briefly holds audio focus, e.g. during a call.
    private val _isSuppressed = MutableStateFlow(false)

    // For the play/stop button: a suppressed player resumes by itself, so a tap stops it.
    val showsStop: StateFlow<Boolean> = combine(_isPlaying, _isSuppressed) { playing, suppressed ->
        playing || suppressed
    }.stateIn(scope, SharingStarted.Eagerly, false)

    // Emits when playback ends or is interrupted, or the user changes the station.
    // Rebuffering, automatic retries and automatic station switches don't count.
    private val _interruptions = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val interruptions: SharedFlow<Unit> = _interruptions.asSharedFlow()

    val metadata: StateFlow<IcyMetadata?> = icyMetadataHolder.metadata


    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    // Requested before the controller was connected; started as soon as it is.
    private var pendingMediaItem: MediaItem? = null

    private var retryCount = 0
    private val maxRetries = 5
    private val offlineGracePeriodMs = 3_000L
    private var lastStation: Station? = null
    private var retryJob: Job? = null

    init {
        connect()
    }

    private fun connect() {
        val sessionToken = SessionToken(context, ComponentName(context, RadioMiiPlayerService::class.java))
        controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture?.addListener({
            controller = controllerFuture?.get()
            controller?.addListener(playerListener)
            pendingMediaItem?.let { startPlayback(it) }
            pendingMediaItem = null
        }, ContextCompat.getMainExecutor(context))
    }

    @Suppress("unused")
    fun release() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        pendingMediaItem = null
    }

    // automatic: switched by the app itself (scheduled news), not by the user.
    fun playStation(station: Station, automatic: Boolean = false) {
        if (!networkMonitor.isConnected()) {
            globalErrorManager.emitError(GlobalError.NO_INTERNET)
            return
        }

        lastStation = station
        val previousUuid = _activeStation.value?.stationuuid
        if (!automatic && previousUuid != station.stationuuid && (_isPlaying.value || _isLoading.value)) {
            _interruptions.tryEmit(Unit)
        }
        retryJob?.cancel()
        retryJob = null
        retryCount = 0
        _activeStation.value = station
        icyMetadataHolder.clear()

        scope.launch {
            settingsDataStore.setActiveStation(station)
        }

        val mediaItem = MediaItem.Builder()
            .setUri(station.streamUrl)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(station.displayName)
                    .setArtist("")
                    .setArtworkUri(
                        if (station.favicon.isNotBlank()) station.favicon.toUri() else null
                    )
                    .build()
            )
            .build()

        if (controller == null) pendingMediaItem = mediaItem else startPlayback(mediaItem)
    }

    private fun startPlayback(mediaItem: MediaItem) {
        controller?.let {
            it.setMediaItem(mediaItem)
            it.prepare()
            it.play()
        }
    }

    // Updates the custom display name of the active station in memory so NowPlayingBar / Sheet
    // re-render immediately without waiting for the next stream start.
    fun updateStationName(customName: String?) {
        _activeStation.value = _activeStation.value?.copy(customName = customName?.ifBlank { null })
    }

    // Restores the last active station without starting playback.
    fun restoreStation(station: Station) {
        _activeStation.value = station
    }

    // Updates the favicon of the active station in memory so the UI re-renders immediately.
    fun updateStationFavicon(faviconUrl: String) {
        _activeStation.value = _activeStation.value?.copy(favicon = faviconUrl)
    }

    fun togglePlayPause() {
        val ctrl = controller ?: run {
            // Not connected yet: playStation() queues the station.
            _activeStation.value?.let { playStation(it) }
            return
        }
        val state = ctrl.playbackState
        // Not isPlaying: that is false while buffering, which must be cancellable too.
        // playWhenReady alone isn't enough, as it stays true after stop() and errors.
        val isActive = ctrl.playWhenReady &&
                (state == Player.STATE_BUFFERING || state == Player.STATE_READY)

        if (isActive) {
            // Live streams can't be resumed — stop and clear the buffer.
            // Update state immediately; the async onIsPlayingChanged follows but is harmless.
            retryJob?.cancel()
            retryJob = null
            ctrl.stop()
            ctrl.clearMediaItems()
            icyMetadataHolder.clear()
            _isPlaying.value = false
            _isLoading.value = false
            _interruptions.tryEmit(Unit)
        } else if (!networkMonitor.isConnected()) {
            globalErrorManager.emitError(GlobalError.NO_INTERNET)
        } else if (state == Player.STATE_IDLE || state == Player.STATE_ENDED || ctrl.mediaItemCount == 0) {
            // Cold restore, sleep timer, error or ended stream: play() without prepare()
            // would do nothing, so reload the station.
            _activeStation.value?.let { playStation(it) }
        } else {
            ctrl.play()
        }
    }

    fun stop() {
        pendingMediaItem = null
        retryJob?.cancel()
        retryJob = null
        controller?.stop()
        _isPlaying.value = false
        _isLoading.value = false
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            _isPlaying.value = playing
            if (playing) {
                retryCount = 0
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _isLoading.value = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_ENDED) _interruptions.tryEmit(Unit)
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                _interruptions.tryEmit(Unit)
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            _isSuppressed.value = player.playWhenReady &&
                    player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Any externally triggered pause (notification action, headphones unplugged,
            // audio focus loss) must cancel a pending error retry —
            // otherwise playback resumes on its own once the backoff delay elapses.
            if (!playWhenReady) {
                retryJob?.cancel()
                retryJob = null
                _interruptions.tryEmit(Unit)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _isLoading.value = false
            retryJob?.cancel()
            retryJob = scope.launch {
                // Check connectivity on every error: a lost connection doesn't always surface
                // as a network error code. The grace period covers Wi-Fi <-> mobile handovers.
                if (!networkMonitor.isConnected()) {
                    delay(offlineGracePeriodMs)
                    if (!networkMonitor.isConnected()) {
                        retryCount = 0
                        _isPlaying.value = false
                        globalErrorManager.emitError(GlobalError.NO_INTERNET)
                        _interruptions.tryEmit(Unit)
                        return@launch
                    }
                }

                // Online, so the stream itself is failing: retry with backoff.
                if (retryCount < maxRetries) {
                    val delaySeconds = (1L shl retryCount) * 2 // 2, 4, 8, 16, 32s
                    retryCount++
                    delay(delaySeconds * 1000L)

                    _activeStation.value?.let { station ->
                        val mediaItem = MediaItem.Builder()
                            .setUri(station.streamUrl)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(station.displayName)
                                    .setArtist("")
                                    .setArtworkUri(
                                        if (station.favicon.isNotBlank()) station.favicon.toUri() else null
                                    )
                                    .build()
                            )
                            .build()
                        controller?.setMediaItem(mediaItem)
                    }

                    controller?.prepare()
                    controller?.play()
                } else {
                    retryCount = 0
                    _isPlaying.value = false
                    globalErrorManager.emitError(GlobalError.PLAYBACK_ERROR)
                    _interruptions.tryEmit(Unit)
                }
            }
        }
    }
}
