package com.radiomii.service

import com.radiomii.domain.model.SleepTimerState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerTest {

    private val state = MutableStateFlow(SleepTimerState())
    private var expirations = 0

    private fun TestScope.timer() = SleepTimer(
        scope = this,
        state = state,
        onExpired = { expirations++ },
        clock = { testScheduler.currentTime },
    )

    @Test
    fun `expires once after the chosen time`() = runTest {
        timer().start(minutes = 1, cancelOnStop = false)

        advanceTimeBy(59_000)
        assertEquals(0, expirations)
        advanceUntilIdle()

        assertEquals(1, expirations)
        assertFalse(state.value.isActive)
    }

    @Test
    fun `interruption cancels only if chosen`() = runTest {
        val timer = timer()

        timer.start(minutes = 1, cancelOnStop = false)
        timer.onInterrupted()
        assertTrue(state.value.isActive)

        timer.start(minutes = 1, cancelOnStop = true)
        timer.onInterrupted()
        assertFalse(state.value.isActive)

        advanceUntilIdle()
        assertEquals(0, expirations)
    }
}
