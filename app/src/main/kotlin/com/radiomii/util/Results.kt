package com.radiomii.util

import kotlin.coroutines.cancellation.CancellationException

// Like runCatching, but lets cancellation through, so that a cancelled coroutine actually stops.
// Use it around suspending calls.
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
