package com.radiomii.data.remote

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

private const val MAX_ATTEMPTS = 3

// Sends an API request to the preferred server and moves on to the next one if it fails.
class FailoverInterceptor(private val discovery: ServerDiscovery) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val servers = discovery.servers().take(MAX_ATTEMPTS)
        var failure: IOException? = null

        for ((index, server) in servers.withIndex()) {
            val url = chain.request().url.newBuilder().host(server).build()
            try {
                val response = chain.proceed(chain.request().newBuilder().url(url).build())
                if (response.code < 500) return response
                discovery.reportFailure(server)
                // The last server's error response is passed on to the caller.
                if (index == servers.lastIndex) return response
                response.close()
            } catch (e: IOException) {
                // A cancelled request says nothing about the server.
                if (chain.call().isCanceled()) throw e
                discovery.reportFailure(server)
                failure = e
            }
        }
        throw failure ?: IOException("No API server available")
    }
}
