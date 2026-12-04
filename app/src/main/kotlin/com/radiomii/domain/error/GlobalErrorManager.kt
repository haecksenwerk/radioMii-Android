package com.radiomii.domain.error
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton
enum class GlobalError {
    NO_INTERNET,
    // Lost during playback; the player reconnects by itself.
    CONNECTION_LOST,
    SERVER_UNREACHABLE,
    PLAYBACK_ERROR,
    FAVORITES_CORRUPTED,
    FAVORITES_LIMIT,
}
@Singleton
class GlobalErrorManager @Inject constructor() {
    // A Channel, so that errors raised before the UI collects (e.g. at startup) aren't lost.
    private val _errorEvent = Channel<GlobalError>(capacity = 4)
    val errorEvent = _errorEvent.receiveAsFlow()
    fun emitError(error: GlobalError) {
        _errorEvent.trySend(error)
    }
}
