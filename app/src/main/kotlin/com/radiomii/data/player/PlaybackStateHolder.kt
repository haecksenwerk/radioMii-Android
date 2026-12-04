package com.radiomii.data.player

import com.radiomii.domain.model.SleepTimerState
import com.radiomii.domain.model.Station
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

// Playback state that MediaController can't forward. The player service and the UI run in the
// same process, so they share it through this singleton.
interface PlaybackState {
    val activeStation: StateFlow<Station?>
    val sleepTimer: StateFlow<SleepTimerState>
    val isPlayingNews: StateFlow<Boolean>
    // True while the service waits for the network to come back before reconnecting.
    val isWaitingForNetwork: StateFlow<Boolean>
}

// Written by the player service only; the UI gets the read-only PlaybackState.
@Singleton
class PlaybackStateHolder @Inject constructor() : PlaybackState {
    override val activeStation = MutableStateFlow<Station?>(null)
    override val sleepTimer = MutableStateFlow(SleepTimerState())
    override val isPlayingNews = MutableStateFlow(false)
    override val isWaitingForNetwork = MutableStateFlow(false)
}
