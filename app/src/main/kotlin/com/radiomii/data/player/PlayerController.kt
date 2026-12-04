package com.radiomii.data.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.data.remote.NetworkMonitor
import com.radiomii.data.repository.StationRepository
import com.radiomii.domain.error.GlobalError
import com.radiomii.domain.error.GlobalErrorManager
import com.radiomii.domain.model.IcyMetadata
import com.radiomii.domain.model.SleepTimerState
import com.radiomii.domain.model.Station
import com.radiomii.service.RadioMiiPlayerService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

// The UI's view of the player service. Handles what the user does; retries, the sleep timer
// and the news schedule run in the service.
@Singleton
class PlayerController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val stationRepository: StationRepository,
    private val icyMetadataHolder: IcyMetadataHolder,
    private val playbackState: PlaybackStateHolder,
    private val networkMonitor: NetworkMonitor,
    private val globalErrorManager: GlobalErrorManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val activeStation: StateFlow<Station?> = playbackState.activeStation.asStateFlow()
    val sleepTimer: StateFlow<SleepTimerState> = playbackState.sleepTimer.asStateFlow()
    val isPlayingNews: StateFlow<Boolean> = playbackState.isPlayingNews.asStateFlow()
    val metadata: StateFlow<IcyMetadata?> = icyMetadataHolder.metadata

    private val _isPlaying = MutableStateFlow(false)
    private val _isBuffering = MutableStateFlow(false)

    // Waiting for the network counts as loading, so that the user can cancel it.
    val isLoading: StateFlow<Boolean> =
        combine(_isBuffering, playbackState.isWaitingForNetwork) { buffering, waiting ->
            buffering || waiting
        }.stateIn(scope, SharingStarted.Eagerly, false)

    // True while another app briefly holds audio focus, e.g. during a call.
    private val _isSuppressed = MutableStateFlow(false)

    // For the play/stop button: a suppressed player resumes by itself, so a tap stops it.
    val showsStop: StateFlow<Boolean> = combine(_isPlaying, _isSuppressed) { playing, suppressed ->
        playing || suppressed
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    // Requested before the controller was connected; started as soon as it is.
    private var pendingMediaItem: MediaItem? = null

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

    // Plays a station chosen by the user.
    fun playStation(station: Station) {
        if (!networkMonitor.isConnected()) {
            globalErrorManager.emitError(GlobalError.NO_INTERNET)
            return
        }

        val previousUuid = activeStation.value?.stationuuid
        if (previousUuid != station.stationuuid && (_isPlaying.value || isLoading.value)) {
            send(PlaybackCommands.INTERRUPTED)
        }
        send(PlaybackCommands.USER_ACTION)
        playbackState.activeStation.value = station
        icyMetadataHolder.clear()

        scope.launch {
            settingsDataStore.setActiveStation(station)
        }
        // Custom streams only exist on this device.
        if (!station.isCustom) {
            scope.launch { stationRepository.reportClick(station.stationuuid) }
        }

        val mediaItem = station.toMediaItem()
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
        playbackState.activeStation.update { it?.copy(customName = customName?.ifBlank { null }) }
    }

    // Restores the last active station without starting playback.
    fun restoreStation(station: Station) {
        playbackState.activeStation.value = station
    }

    // Updates the favicon of the active station in memory so the UI re-renders immediately.
    fun updateStationFavicon(faviconUrl: String) {
        playbackState.activeStation.update { it?.copy(favicon = faviconUrl) }
    }

    fun togglePlayPause() {
        val ctrl = controller ?: run {
            // Not connected yet: playStation() queues the station.
            activeStation.value?.let { playStation(it) }
            return
        }
        val state = ctrl.playbackState
        // Not isPlaying: that is false while buffering, which must be cancellable too.
        // playWhenReady alone isn't enough, as it stays true after stop() and errors.
        val isActive = playbackState.isWaitingForNetwork.value || ctrl.playWhenReady &&
                (state == Player.STATE_BUFFERING || state == Player.STATE_READY)

        if (isActive) {
            // Live streams can't be resumed — stop and clear the buffer.
            // Update state immediately; the async onIsPlayingChanged follows but is harmless.
            send(PlaybackCommands.USER_ACTION)
            send(PlaybackCommands.INTERRUPTED)
            ctrl.stop()
            ctrl.clearMediaItems()
            icyMetadataHolder.clear()
            _isPlaying.value = false
            _isBuffering.value = false
        } else if (!networkMonitor.isConnected()) {
            globalErrorManager.emitError(GlobalError.NO_INTERNET)
        } else if (state == Player.STATE_IDLE || state == Player.STATE_ENDED || ctrl.mediaItemCount == 0) {
            // Cold restore, sleep timer, error or ended stream: play() without prepare()
            // would do nothing, so reload the station.
            activeStation.value?.let { playStation(it) }
        } else {
            send(PlaybackCommands.USER_ACTION)
            ctrl.play()
        }
    }

    fun startSleepTimer(minutes: Int, cancelOnStop: Boolean) = send(
        PlaybackCommands.SLEEP_TIMER_START,
        Bundle().apply {
            putInt(PlaybackCommands.ARG_MINUTES, minutes)
            putBoolean(PlaybackCommands.ARG_CANCEL_ON_STOP, cancelOnStop)
        },
    )

    fun resetSleepTimer() = send(PlaybackCommands.SLEEP_TIMER_RESET)

    fun skipCurrentNews() = send(PlaybackCommands.SKIP_NEWS)

    private fun send(action: String, args: Bundle = Bundle.EMPTY) {
        controller?.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            _isPlaying.value = playing
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _isBuffering.value = playbackState == Player.STATE_BUFFERING
        }

        override fun onPlayerErrorChanged(error: androidx.media3.common.PlaybackException?) {
            if (error != null) _isBuffering.value = false
        }

        override fun onEvents(player: Player, events: Player.Events) {
            _isSuppressed.value = player.playWhenReady &&
                    player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)
        }
    }
}
