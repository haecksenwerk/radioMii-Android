package com.radiomii.service

import com.radiomii.domain.model.SleepTimerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

// Stops playback after a chosen time. Runs in the player service.
class SleepTimer(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<SleepTimerState>,
    private val onExpired: () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var timerJob: Job? = null

    fun start(minutes: Int, cancelOnStop: Boolean) {
        timerJob?.cancel()
        val endTime = clock() + minutes * 60_000L
        state.value = SleepTimerState(
            isActive = true,
            endTimeMs = endTime,
            selectedMinutes = minutes,
            cancelOnStop = cancelOnStop,
            remainingMs = minutes * 60_000L,   // initialize so UI shows full bar immediately
        )

        timerJob = scope.launch {
            while (true) {
                delay(1_000L)
                // StateFlow needs an explicit field change to emit on each tick.
                val remaining = (endTime - clock()).coerceAtLeast(0L)
                state.value = state.value.copy(remainingMs = remaining)
                if (remaining <= 0L) {
                    onExpired()
                    reset()
                    break
                }
            }
        }
    }

    fun reset() {
        timerJob?.cancel()
        timerJob = null
        state.value = SleepTimerState(
            isActive = false,
            selectedMinutes = state.value.selectedMinutes,
            cancelOnStop = state.value.cancelOnStop,
        )
    }

    // Playback was stopped or interrupted, which cancels the timer if the user chose that.
    fun onInterrupted() {
        if (state.value.isActive && state.value.cancelOnStop) reset()
    }
}
