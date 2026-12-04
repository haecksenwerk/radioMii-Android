package com.radiomii.data.player

import com.radiomii.domain.model.SleepTimerState
import com.radiomii.domain.model.Station
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

// State shared between the player service and the UI, which run in the same process.
// Like IcyMetadataHolder, it carries what MediaController can't forward.
@Singleton
class PlaybackStateHolder @Inject constructor() {
    val activeStation = MutableStateFlow<Station?>(null)
    val sleepTimer = MutableStateFlow(SleepTimerState())
    val isPlayingNews = MutableStateFlow(false)
    // True while the service waits for the network to come back before reconnecting.
    val isWaitingForNetwork = MutableStateFlow(false)
}
