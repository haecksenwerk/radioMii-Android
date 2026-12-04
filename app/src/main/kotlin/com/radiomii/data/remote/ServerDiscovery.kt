package com.radiomii.data.remote

import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

private const val DISCOVERY_HOST = "all.api.radio-browser.info"
private const val SERVER_SUFFIX = ".api.radio-browser.info"
private val FALLBACKS = listOf("de1.api.radio-browser.info", "de2.api.radio-browser.info")
private const val CACHE_TTL_MS = 3_600_000L // 1 hour

// DNS lookup plus reverse lookup, as recommended by the radio-browser API documentation.
private fun lookUpServers(): List<String> =
    InetAddress.getAllByName(DISCOVERY_HOST)
        .map { it.canonicalHostName }
        .filter { it.endsWith(SERVER_SUFFIX) && it != DISCOVERY_HOST }

// Keeps the list of API servers in the order in which they should be tried.
// All methods block and must not be called on the main thread.
@Singleton
class ServerDiscovery internal constructor(
    private val lookUp: () -> List<String>,
    private val clock: () -> Long,
) {
    @Inject constructor() : this(::lookUpServers, System::currentTimeMillis)

    private var cached: List<String> = emptyList()
    private var cacheTime = 0L

    @Synchronized
    fun servers(): List<String> {
        if (cached.isNotEmpty() && clock() - cacheTime < CACHE_TTL_MS) return cached

        val found = runCatching(lookUp).getOrDefault(emptyList()).distinct().shuffled()
        val servers = (found + FALLBACKS).distinct()
        // A failed lookup isn't cached, so that the next request tries again.
        if (found.isNotEmpty()) {
            cached = servers
            cacheTime = clock()
        } else {
            cached = emptyList()
        }
        return servers
    }

    // Moves a failing server to the end of the list.
    @Synchronized
    fun reportFailure(server: String) {
        if (server in cached) cached = cached - server + server
    }
}
