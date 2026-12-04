package com.radiomii.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.radiomii.MainActivity
import com.radiomii.data.player.IcyMetadataHolder
import com.radiomii.data.player.PlaybackCommands
import com.radiomii.data.player.PlaybackStateHolder
import com.radiomii.data.player.toMediaItem
import com.radiomii.data.prefs.SettingsDataStore
import com.radiomii.data.remote.NetworkMonitor
import com.radiomii.data.repository.FavoritesRepository
import com.radiomii.domain.error.GlobalError
import com.radiomii.domain.error.GlobalErrorManager
import com.radiomii.domain.model.IcyMetadata
import com.radiomii.domain.model.Station
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class RadioMiiPlayerService : MediaSessionService() {

    @Inject lateinit var metadataHolder: IcyMetadataHolder
    @Inject lateinit var settingsDataStore: SettingsDataStore
    @Inject lateinit var favoritesRepository: FavoritesRepository
    @Inject lateinit var playbackState: PlaybackStateHolder
    @Inject lateinit var networkMonitor: NetworkMonitor
    @Inject lateinit var globalErrorManager: GlobalErrorManager

    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Playback logic lives here, so that it doesn't depend on the UI.
    private lateinit var sleepTimer: SleepTimer
    private lateinit var newsScheduler: NewsScheduler
    private lateinit var retry: StreamRetry

    override fun onCreate() {
        super.onCreate()

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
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

        setUpPlaybackLogic(player)

        // ICY metadata goes to the shared holder (MediaController doesn't reliably forward it).
        // Also update MediaSession metadata so the OS notification shows track info.
        player.addListener(object : Player.Listener {
            override fun onMetadata(metadata: Metadata) {
                for (i in 0 until metadata.length()) {
                    val entry = metadata[i]
                    if (entry is IcyInfo) {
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
                            player.replaceMediaItem(
                                0,
                                current.buildUpon().setMediaMetadata(updatedMeta).build()
                            )
                        }
                        return
                    }
                }
            }
        })

        val activityIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(activityIntent)
            .setCallback(sessionCallback)
            .build()
    }

    private fun setUpPlaybackLogic(player: ExoPlayer) {
        retry = StreamRetry(
            scope = serviceScope,
            isConnected = networkMonitor::isConnected,
            awaitConnection = networkMonitor::awaitConnection,
            restart = {
                playbackState.activeStation.value?.let { player.start(it) }
            },
            setWaiting = { playbackState.isWaitingForNetwork.value = it },
            onOffline = { globalErrorManager.emitError(GlobalError.NO_INTERNET) },
            onPlaybackFailed = {
                globalErrorManager.emitError(GlobalError.PLAYBACK_ERROR)
                sleepTimer.onInterrupted()
            },
            onReconnectExpired = { sleepTimer.onInterrupted() },
            clock = SystemClock::elapsedRealtime,
        )

        sleepTimer = SleepTimer(
            scope = serviceScope,
            state = playbackState.sleepTimer,
            onExpired = {
                retry.cancel()
                player.stop()
            },
        )
        serviceScope.launch {
            val minutes = settingsDataStore.sleepTimerMinutesFlow.first()
            val cancelOnStop = settingsDataStore.sleepTimerCancelOnStopFlow.first()
            playbackState.sleepTimer.update {
                it.copy(selectedMinutes = minutes, cancelOnStop = cancelOnStop)
            }
        }

        newsScheduler = NewsScheduler(
            scope = serviceScope,
            settings = settingsDataStore.settingsFlow,
            favorites = favoritesRepository.favoritesFlow,
            isPlayingNews = playbackState.isPlayingNews,
            currentStation = { playbackState.activeStation.value },
            isPlaying = { player.isPlaying },
            switchTo = { switchStation(player, it) },
        )

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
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
                // Any externally triggered pause (notification action, headphones unplugged,
                // audio focus loss) must cancel a pending error retry —
                // otherwise playback resumes on its own once the backoff delay elapses.
                if (!playWhenReady) {
                    retry.cancel()
                    sleepTimer.onInterrupted()
                }
            }

            override fun onPlayerError(error: PlaybackException) = retry.onError()
        })
    }

    private fun Player.start(station: Station) {
        setMediaItem(station.toMediaItem())
        prepare()
        play()
    }

    // Automatic station switch (scheduled news).
    private fun switchStation(player: Player, station: Station) {
        if (!networkMonitor.isConnected()) {
            globalErrorManager.emitError(GlobalError.NO_INTERNET)
            return
        }
        retry.reset()
        playbackState.activeStation.value = station
        metadataHolder.clear()
        serviceScope.launch { settingsDataStore.setActiveStation(station) }
        player.start(station)
    }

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

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                PlaybackCommands.USER_ACTION -> {
                    newsScheduler.cancelNewsMode()
                    retry.reset()
                }
                PlaybackCommands.INTERRUPTED -> sleepTimer.onInterrupted()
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
        val player = mediaSession?.player ?: return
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
        playbackState.isPlayingNews.value = false
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
