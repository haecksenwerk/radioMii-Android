package com.radiomii.data.player

// Custom session commands that the app's MediaController sends to the player service.
object PlaybackCommands {
    // The user chose a station or pressed play/stop: ends news mode and pending retries.
    const val USER_ACTION = "com.radiomii.USER_ACTION"
    // The user stopped playback or switched stations while it was running.
    const val INTERRUPTED = "com.radiomii.INTERRUPTED"
    const val SLEEP_TIMER_START = "com.radiomii.SLEEP_TIMER_START"
    const val SLEEP_TIMER_RESET = "com.radiomii.SLEEP_TIMER_RESET"
    const val SKIP_NEWS = "com.radiomii.SKIP_NEWS"

    const val ARG_MINUTES = "minutes"
    const val ARG_CANCEL_ON_STOP = "cancelOnStop"

    val ALL = listOf(USER_ACTION, INTERRUPTED, SLEEP_TIMER_START, SLEEP_TIMER_RESET, SKIP_NEWS)
}
