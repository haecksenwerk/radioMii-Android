package com.radiomii.data.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.radiomii.data.remote.NetworkMonitor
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

// The UI's connection to the player service, which owns all playback logic.
@Singleton
class PlayerController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    icyMetadataHolder: IcyMetadataHolder,
    playbackState: PlaybackState,
    private val networkMonitor: NetworkMonitor,
    private val globalErrorManager: GlobalErrorManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val activeStation: StateFlow<Station?> = playbackState.activeStation
    val sleepTimer: StateFlow<SleepTimerState> = playbackState.sleepTimer
    val isPlayingNews: StateFlow<Boolean> = playbackState.isPlayingNews
    val metadata: StateFlow<IcyMetadata?> = icyMetadataHolder.metadata
    private val isWaitingForNetwork = playbackState.isWaitingForNetwork

    private val _isPlaying = MutableStateFlow(false)
    private val _isBuffering = MutableStateFlow(false)

    // Waiting for the network counts as loading, so that the user can cancel it.
    val isLoading: StateFlow<Boolean> =
        combine(_isBuffering, isWaitingForNetwork) { buffering, waiting ->
            buffering || waiting
        }.stateIn(scope, SharingStarted.Eagerly, false)

    // True while another app briefly holds audio focus, e.g. during a call.
    private val _isSuppressed = MutableStateFlow(false)

    // For the play/stop button: a suppressed player resumes by itself, so a tap stops it.
    val showsStop: StateFlow<Boolean> = combine(_isPlaying, _isSuppressed) { playing, suppressed ->
        playing || suppressed
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private var controller: MediaController? = null
    private var isReleased = false
    // Requests made while not connected; carried out as soon as the connection is up.
    private var pendingStation: Station? = null
    private val pendingCommands = mutableListOf<(MediaController) -> Unit>()

    init {
        connect()
    }

    private fun connect() {
        val sessionToken = SessionToken(context, ComponentName(context, RadioMiiPlayerService::class.java))
        val future = MediaController.Builder(context, sessionToken)
            .setListener(object : MediaController.Listener {
                // The service went away: connect again, which recreates it.
                override fun onDisconnected(controller: MediaController) {
                    this@PlayerController.controller = null
                    if (!isReleased) connect()
                }
            })
            .buildAsync()
        future.addListener({
            val ctrl = runCatching { future.get() }.getOrNull() ?: return@addListener
            if (isReleased) {
                ctrl.release()
                return@addListener
            }
            controller = ctrl
            ctrl.addListener(playerListener)
            updateState(ctrl)
            pendingStation?.let { start(ctrl, it) }
            pendingStation = null
            pendingCommands.forEach { it(ctrl) }
            pendingCommands.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    @Suppress("unused")
    fun release() {
        isReleased = true
        pendingStation = null
        pendingCommands.clear()
        controller?.release()
        controller = null
    }

    // Plays a station chosen by the user.
    fun playStation(station: Station) {
        if (!networkMonitor.isConnected()) {
            globalErrorManager.emitError(GlobalError.NO_INTERNET)
            return
        }
        // Not connected yet: a later choice replaces an earlier one.
        controller?.let { start(it, station) } ?: run { pendingStation = station }
    }

    private fun start(ctrl: MediaController, station: Station) {
        ctrl.setMediaItem(station.toMediaItem())
        ctrl.prepare()
        ctrl.play()
    }

    fun togglePlayPause() {
        val ctrl = controller ?: run {
            activeStation.value?.let { playStation(it) }
            return
        }
        val state = ctrl.playbackState
        // Not isPlaying: that is false while buffering, which must be cancellable too.
        // playWhenReady alone isn't enough, as it stays true after stop() and errors.
        val isActive = isWaitingForNetwork.value ||
                (ctrl.playWhenReady && (state == Player.STATE_BUFFERING || state == Player.STATE_READY))

        if (isActive) {
            // Live streams can't be resumed — stop and clear the buffer.
            ctrl.stop()
            ctrl.clearMediaItems()
            // Update state immediately; the async onIsPlayingChanged follows but is harmless.
            _isPlaying.value = false
            _isBuffering.value = false
        } else if (!networkMonitor.isConnected()) {
            globalErrorManager.emitError(GlobalError.NO_INTERNET)
        } else {
            // The service reloads the station if the player was stopped or failed.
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
        val command: (MediaController) -> Unit = {
            it.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args)
        }
        controller?.let(command) ?: pendingCommands.add(command)
    }

    private fun updateState(player: Player) {
        _isPlaying.value = player.isPlaying
        _isBuffering.value = player.playbackState == Player.STATE_BUFFERING
        _isSuppressed.value = player.playWhenReady &&
                player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY)
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = updateState(player)
    }
}
