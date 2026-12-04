package com.radiomii.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamRetryTest {

    private var connected = true
    private val networkBack = CompletableDeferred<Unit>()
    private var restarts = 0
    private var waiting = false
    private var offlineReports = 0
    private var failures = 0
    private var expired = 0
    private var sleptMs = 0L

    private fun TestScope.retry() = StreamRetry(
        scope = this,
        isConnected = { connected },
        awaitConnection = { networkBack.await() },
        restart = { restarts++ },
        setWaiting = { waiting = it },
        onOffline = { offlineReports++ },
        onPlaybackFailed = { failures++ },
        onReconnectExpired = { expired++ },
        clock = { testScheduler.currentTime + sleptMs },
    )

    @Test
    fun `retries with backoff and then gives up`() = runTest {
        val retry = retry()

        for (seconds in listOf(2L, 4L, 8L, 16L, 32L)) {
            val before = restarts
            retry.onError()
            advanceTimeBy(seconds * 1000)
            assertEquals(before, restarts)
            runCurrent()
            assertEquals(before + 1, restarts)
        }
        retry.onError()
        advanceUntilIdle()

        assertEquals(5, restarts)
        assertEquals(1, failures)
    }

    @Test
    fun `reconnects when the network comes back`() = runTest {
        val retry = retry()
        connected = false

        retry.onError()
        advanceTimeBy(10_000)
        assertTrue(waiting)
        assertEquals(1, offlineReports)
        assertEquals(0, restarts)

        networkBack.complete(Unit)
        runCurrent()

        assertFalse(waiting)
        assertEquals(1, restarts)
    }

    @Test
    fun `stops waiting after the reconnect window`() = runTest {
        val retry = retry()
        connected = false

        retry.onError()
        advanceUntilIdle()

        assertFalse(waiting)
        assertEquals(0, restarts)
        assertEquals(1, expired)
    }

    @Test
    fun `does not resume if the device slept past the window`() = runTest {
        val retry = retry()
        connected = false
        retry.onError()
        advanceTimeBy(10_000)

        sleptMs = RECONNECT_WINDOW_MS
        networkBack.complete(Unit)
        runCurrent()

        assertEquals(0, restarts)
        assertEquals(1, expired)
    }

    @Test
    fun `cancel drops a pending reconnect`() = runTest {
        val retry = retry()
        connected = false
        retry.onError()
        advanceTimeBy(10_000)

        retry.cancel()
        networkBack.complete(Unit)
        advanceUntilIdle()

        assertFalse(waiting)
        assertEquals(0, restarts)
        assertEquals(0, expired)
    }
}
