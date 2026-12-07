package com.radiomii.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.radiomii.MainActivity
import com.radiomii.data.player.IcyMetadataHolder
import com.radiomii.data.player.PlaybackCommands
import com.radiomii.data.player.PlaybackStateHolder
import com.radiomii.data.player.toMediaItem
import com.radiomii.data.player.toStation
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.data.remote.NetworkMonitor
import com.radiomii.data.repository.FavoritesRepository
import com.radiomii.data.repository.HistoryRepository
import com.radiomii.data.repository.StationRepository
import com.radiomii.domain.error.GlobalError
import com.radiomii.domain.error.GlobalErrorManager
import com.radiomii.domain.history.TrackFilter
import com.radiomii.domain.model.IcyMetadata
import com.radiomii.domain.model.Station
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// Owns playback: the player, the active station, retries, the sleep timer and the news schedule.
// The app only sends requests through its MediaController, so that all of this keeps working
// without the UI.
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class RadioMiiPlayerService : MediaSessionService() {

    @Inject lateinit var metadataHolder: IcyMetadataHolder
    @Inject lateinit var settingsDataStore: SettingsDataStore
    @Inject lateinit var favoritesRepository: FavoritesRepository
    @Inject lateinit var stationRepository: StationRepository
    @Inject lateinit var playbackState: PlaybackStateHolder
    @Inject lateinit var networkMonitor: NetworkMonitor
    @Inject lateinit var globalErrorManager: GlobalErrorManager
    @Inject lateinit var historyRepository: HistoryRepository

    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var player: ExoPlayer
    private lateinit var retry: StreamRetry
    private lateinit var sleepTimer: SleepTimer
    private lateinit var newsScheduler: NewsScheduler
    private lateinit var trackRecorder: TrackRecorder

    // Mirrors player.isPlaying for the track recorder.
    private val isPlaying = MutableStateFlow(false)

    // Latest favorites, for their custom names and icons.
    private var favorites: List<Station> = emptyList()

    override fun onCreate() {
        super.onCreate()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ 10_000,
                        /* maxBufferMs = */ 30_000,
                        /* bufferForPlaybackMs = */ 1_000,
                        /* bufferForPlaybackAfterRebufferMs = */ 1_000,
                    )
                    .build()
            )
            .setHandleAudioBecomingNoisy(true)
            // Holds a Wi-Fi lock in addition to the CPU wake lock, for screen-off streaming.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setLoadErrorHandlingPolicy(StreamLoadErrorPolicy(networkMonitor::isConnected))
            )
            .build()
        player.addListener(playerListener)

        // Created here rather than at declaration, as they need the injected fields.
        // Their callbacks only run later, so the order doesn't matter.
        retry = StreamRetry(
            scope = serviceScope,
            isConnected = networkMonitor::isConnected,
            awaitConnection = networkMonitor::awaitConnection,
            restart = ::restartStream,
            setWaiting = { playbackState.isWaitingForNetwork.value = it },
            onOffline = { showIfVisible(GlobalError.CONNECTION_LOST) },
            onPlaybackFailed = ::onStreamFailed,
            onReconnectExpired = { sleepTimer.onInterrupted() },
            clock = SystemClock::elapsedRealtime,
        )
        sleepTimer = SleepTimer(
            scope = serviceScope,
            state = playbackState.sleepTimer,
            onExpired = ::onSleepTimerExpired,
        )
        newsScheduler = NewsScheduler(
            scope = serviceScope,
            settings = settingsDataStore.settingsFlow,
            favorites = favoritesRepository.favoritesFlow,
            isPlayingNews = playbackState.isPlayingNews,
            currentStation = { playbackState.activeStation.value },
            // Buffering or a phone call don't end playback; the news must still return then.
            isPlaying = {
                isBusy() || (player.playWhenReady &&
                    player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            },
            switchTo = ::switchToNews,
        )

        trackRecorder = TrackRecorder(
            scope = serviceScope,
            record = { historyRepository.record(it.station, it.artist, it.title) },
        )

        restoreState()
        observeTracks()

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .setCallback(sessionCallback)
            .build()
    }

    private fun restoreState() {
        serviceScope.launch {
            val minutes = settingsDataStore.sleepTimerMinutesFlow.first()
            val cancelOnStop = settingsDataStore.sleepTimerCancelOnStopFlow.first()
            playbackState.sleepTimer.update {
                it.copy(selectedMinutes = minutes, cancelOnStop = cancelOnStop)
            }
        }
        // The last station is shown again, but not played.
        serviceScope.launch {
            val saved = settingsDataStore.activeStationFlow.first() ?: return@launch
            if (playbackState.activeStation.value == null) {
                playbackState.activeStation.value = withFavoriteData(saved)
            }
        }
        serviceScope.launch {
            favoritesRepository.favoritesFlow.collect {
                favorites = it
                refreshActiveStation()
            }
        }
    }

    // Feeds the track recorder: only songs that play, outside the scheduled news and while the
    // history is enabled, count.
    private fun observeTracks() {
        serviceScope.launch {
            combine(
                metadataHolder.metadata,
                playbackState.activeStation,
                isPlaying,
                playbackState.isPlayingNews,
                settingsDataStore.settingsFlow.map { it.historyEnabled }.distinctUntilChanged(),
            ) { metadata, station, playing, news, enabled ->
                if (!enabled || !playing || news || station == null || metadata == null) return@combine null
                if (!TrackFilter.isMusic(metadata.artist, metadata.title, station.displayName)) {
                    return@combine null
                }
                TrackCandidate(station, metadata.artist, metadata.title)
            }.collect { trackRecorder.update(it) }
        }
    }

    // ─── Starting and stopping ──────────────────────────────────────────────

    // The user chose this station, or resumed it with an empty playlist.
    private fun onUserStart(station: Station): MediaItem {
        val previous = playbackState.activeStation.value
        if (previous?.stationuuid != station.stationuuid && isBusy()) sleepTimer.onInterrupted()
        onUserInteraction()
        setActiveStation(station)
        // Custom streams only exist on this device.
        if (!station.isCustom) {
            serviceScope.launch { stationRepository.reportClick(station.stationuuid) }
        }
        return checkNotNull(playbackState.activeStation.value).toMediaItem()
    }

    // Any play, pause or stop request ends news mode and a pending retry.
    private fun onUserInteraction() {
        newsScheduler.cancelNewsMode()
        retry.reset()
    }

    private fun onUserStop() {
        onUserInteraction()
        sleepTimer.onInterrupted()
        metadataHolder.clear()
    }

    // Station switch by the news schedule, which doesn't count as a user action.
    private fun switchToNews(station: Station) {
        if (!networkMonitor.isConnected()) {
            showIfVisible(GlobalError.NO_INTERNET)
            return
        }
        retry.reset()
        setActiveStation(station)
        player.start(checkNotNull(playbackState.activeStation.value))
    }

    private fun restartStream() {
        if (!player.playWhenReady) return
        playbackState.activeStation.value?.let { player.start(it) }
    }

    private fun onStreamFailed() {
        showIfVisible(GlobalError.PLAYBACK_ERROR)
        sleepTimer.onInterrupted()
    }

    private fun onSleepTimerExpired() {
        // A pending reconnect must not resume playback afterwards.
        retry.cancel()
        player.stop()
    }

    private fun Player.start(station: Station) {
        setMediaItem(station.toMediaItem())
        prepare()
        play()
    }

    private fun isBusy(): Boolean =
        player.isPlaying || playbackState.isWaitingForNetwork.value ||
                (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)

    // ─── Active station ─────────────────────────────────────────────────────

    private fun setActiveStation(station: Station) {
        val active = withFavoriteData(station)
        playbackState.activeStation.value = active
        metadataHolder.clear()
        serviceScope.launch { settingsDataStore.setActiveStation(active) }
    }

    // A station started from the search lacks the user's name and icon of the favorite.
    private fun withFavoriteData(station: Station): Station {
        val favorite = favorites.firstOrNull { it.stationuuid == station.stationuuid } ?: return station
        return station.copy(customName = favorite.customName, favicon = favorite.favicon)
    }

    // Applies a renamed favorite or a new icon to the active station and the notification.
    private fun refreshActiveStation() {
        val active = playbackState.activeStation.value ?: return
        val updated = withFavoriteData(active)
        if (updated == active) return
        playbackState.activeStation.value = updated
        serviceScope.launch { settingsDataStore.setActiveStation(updated) }

        if (player.mediaItemCount == 0) return
        val current = player.getMediaItemAt(0)
        if (current.mediaId != updated.stationuuid) return
        val metadata = current.mediaMetadata.buildUpon()
            .setTitle(updated.displayName)
            .setArtworkUri(updated.favicon.takeIf { it.isNotBlank() }?.toUri())
            .build()
        player.replaceMediaItem(0, current.buildUpon().setMediaMetadata(metadata).build())
    }

    // ─── Errors ─────────────────────────────────────────────────────────────

    // Connection notices are only useful right away; queued up they'd show long after the fact.
    private fun showIfVisible(error: GlobalError) {
        if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            globalErrorManager.emitError(error)
        }
    }

    // ─── Player events ──────────────────────────────────────────────────────

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@RadioMiiPlayerService.isPlaying.value = isPlaying
            if (isPlaying) retry.onPlaying()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) sleepTimer.onInterrupted()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                sleepTimer.onInterrupted()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Any pause (notification action, headphones unplugged, audio focus loss) must cancel
            // a pending retry, otherwise playback resumes on its own once the delay elapses.
            if (!playWhenReady) {
                retry.cancel()
                sleepTimer.onInterrupted()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // A paused stream must stay paused: a retry would start playback on its own.
            if (player.playWhenReady) retry.onError()
        }

        // ICY metadata goes to the shared holder (MediaController doesn't reliably forward it).
        // Also update MediaSession metadata so the OS notification shows track info.
        override fun onMetadata(metadata: Metadata) {
            for (i in 0 until metadata.length()) {
                val entry = metadata[i]
                if (entry !is IcyInfo) continue
                val raw = entry.title ?: continue
                val parts = raw.split(" - ", limit = 2)
                val icyMeta = if (parts.size == 2)
                    IcyMetadata(artist = parts[0].trim(), title = parts[1].trim(), rawTitle = raw)
                else IcyMetadata(rawTitle = raw)

                metadataHolder.update(icyMeta)

                // replaceMediaItem() swaps only the metadata, playback is not interrupted.
                if (player.mediaItemCount > 0) {
                    val current = player.getMediaItemAt(0)
                    val updatedMeta = current.mediaMetadata.buildUpon()
                        .setArtist(if (parts.size == 2) parts[0].trim() else raw)
                        .setSubtitle(if (parts.size == 2) parts[1].trim() else null)
                        .build()
                    player.replaceMediaItem(0, current.buildUpon().setMediaMetadata(updatedMeta).build())
                }
                return
            }
        }
    }

    // ─── Session ────────────────────────────────────────────────────────────

    private val sessionCallback = object : MediaSession.Callback {
        // Only this app may send the custom commands.
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val result = super.onConnect(session, controller)
            if (!result.isAccepted || controller.uid != Process.myUid()) return result

            val commands = result.availableSessionCommands.buildUpon()
            PlaybackCommands.ALL.forEach { commands.add(SessionCommand(it, Bundle.EMPTY)) }
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands.build())
                .setAvailablePlayerCommands(result.availablePlayerCommands)
                .build()
        }

        // Covers the app, the notification and media buttons alike.
        override fun onPlayerCommandRequest(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            playerCommand: Int,
        ): Int {
            when (playerCommand) {
                Player.COMMAND_PLAY_PAUSE -> onUserInteraction()
                Player.COMMAND_STOP -> onUserStop()
            }
            return super.onPlayerCommandRequest(session, controller, playerCommand)
        }

        override fun onSetMediaItems(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val station = mediaItems.singleOrNull()?.toStation()
                ?: return super.onSetMediaItems(session, controller, mediaItems, startIndex, startPositionMs)
            return Futures.immediateFuture(
                MediaItemsWithStartPosition(listOf(onUserStart(station)), 0, C.TIME_UNSET)
            )
        }

        // Play with an empty playlist, e.g. after a stop or from a Bluetooth device.
        override fun onPlaybackResumption(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            fun resume(station: Station): MediaItemsWithStartPosition {
                val item = if (isForPlayback) onUserStart(station) else station.toMediaItem()
                return MediaItemsWithStartPosition(listOf(item), 0, C.TIME_UNSET)
            }
            playbackState.activeStation.value?.let { return Futures.immediateFuture(resume(it)) }

            // Right after the service starts, restoreState() may not have read the last station yet.
            val future = SettableFuture.create<MediaItemsWithStartPosition>()
            val job = serviceScope.launch {
                val saved = settingsDataStore.activeStationFlow.first()
                val station = playbackState.activeStation.value ?: saved?.let(::withFavoriteData)
                if (station == null) {
                    future.setException(UnsupportedOperationException("No station"))
                } else {
                    future.set(resume(station))
                }
            }
            job.invokeOnCompletion { if (it != null) future.cancel(false) }
            return future
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                PlaybackCommands.SLEEP_TIMER_START -> {
                    val minutes = args.getInt(PlaybackCommands.ARG_MINUTES)
                    val cancelOnStop = args.getBoolean(PlaybackCommands.ARG_CANCEL_ON_STOP)
                    sleepTimer.start(minutes, cancelOnStop)
                    serviceScope.launch {
                        settingsDataStore.setSleepTimerMinutes(minutes)
                        settingsDataStore.setSleepTimerCancelOnStop(cancelOnStop)
                    }
                }
                PlaybackCommands.SLEEP_TIMER_RESET -> sleepTimer.reset()
                PlaybackCommands.SKIP_NEWS -> newsScheduler.skipCurrentNews()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
            return
        }
        // When background playback is disabled, stop the player when the task is removed
        serviceScope.launch {
            val settings = settingsDataStore.settingsFlow.first()
            if (!settings.backgroundPlayback) {
                // A pending reconnect must not resume playback later.
                retry.cancel()
                player.stop()
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        // The timers end with the service; the shared state must say so.
        retry.cancel()
        sleepTimer.reset()
        trackRecorder.cancel()
        playbackState.isPlayingNews.value = false
        serviceScope.cancel()
        mediaSession?.release()
        mediaSession = null
        player.release()
        super.onDestroy()
    }
}
