package com.radiomii.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val MAX_RETRIES = 5
private const val OFFLINE_GRACE_MS = 3_000L
// Beyond this, radio starting on its own would come as a surprise.
internal const val RECONNECT_WINDOW_MS = 5 * 60_000L

// Decides what happens after a playback error: retry with backoff while online, or wait for the
// network to come back and reconnect.
class StreamRetry(
    private val scope: CoroutineScope,
    private val isConnected: () -> Boolean,
    private val awaitConnection: suspend () -> Unit,
    private val restart: () -> Unit,
    private val setWaiting: (Boolean) -> Unit,
    private val onOffline: () -> Unit,
    // The stream failed even after all retries.
    private val onPlaybackFailed: () -> Unit,
    // The network didn't come back in time.
    private val onReconnectExpired: () -> Unit,
    // Must keep running during deep sleep, so that a stale reconnect is recognized.
    private val clock: () -> Long,
) {
    private var retryCount = 0
    private var job: Job? = null

    fun onError() {
        job?.cancel()
        setWaiting(false)
        job = scope.launch {
            // Check connectivity on every error: a lost connection doesn't always surface
            // as a network error code. The grace period covers Wi-Fi <-> mobile handovers.
            if (!isConnected()) {
                delay(OFFLINE_GRACE_MS)
                if (!isConnected()) {
                    reconnectWhenOnline()
                    return@launch
                }
            }

            // Online, so the stream itself is failing: retry with backoff.
            if (retryCount < MAX_RETRIES) {
                val delaySeconds = (1L shl retryCount) * 2 // 2, 4, 8, 16, 32s
                retryCount++
                delay(delaySeconds * 1000L)
                restart()
            } else {
                retryCount = 0
                onPlaybackFailed()
            }
        }
    }

    private suspend fun reconnectWhenOnline() {
        retryCount = 0
        val offlineSince = clock()
        setWaiting(true)
        onOffline()
        val isBack = withTimeoutOrNull(RECONNECT_WINDOW_MS) { awaitConnection() } != null
        setWaiting(false)
        if (isBack && clock() - offlineSince <= RECONNECT_WINDOW_MS) restart() else onReconnectExpired()
    }

    fun onPlaying() {
        retryCount = 0
    }

    // Drops a pending retry or reconnect.
    fun cancel() {
        job?.cancel()
        job = null
        setWaiting(false)
    }

    fun reset() {
        cancel()
        retryCount = 0
    }
}
