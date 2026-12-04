package com.radiomii.data.player

// Custom session commands that the app's MediaController sends to the player service.
// Starting and stopping go through the regular player commands.
object PlaybackCommands {
    const val SLEEP_TIMER_START = "com.radiomii.SLEEP_TIMER_START"
    const val SLEEP_TIMER_RESET = "com.radiomii.SLEEP_TIMER_RESET"
    const val SKIP_NEWS = "com.radiomii.SKIP_NEWS"

    const val ARG_MINUTES = "minutes"
    const val ARG_CANCEL_ON_STOP = "cancelOnStop"

    val ALL = listOf(SLEEP_TIMER_START, SLEEP_TIMER_RESET, SKIP_NEWS)
}
