package com.radiomii.data.repository

import com.radiomii.data.remote.FailoverInterceptor
import com.radiomii.data.remote.RadioBrowserService
import com.radiomii.data.remote.ServerDiscovery
import com.radiomii.data.remote.dto.VoteResultDto
import com.radiomii.data.remote.dto.toDomain
import com.radiomii.domain.model.Country
import com.radiomii.domain.model.SearchOptions
import com.radiomii.domain.model.SearchMode
import com.radiomii.domain.model.Station
import com.radiomii.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private const val PAGE_SIZE = 50

@Singleton
class StationRepository @Inject constructor(
    serverDiscovery: ServerDiscovery,
    okHttpClient: OkHttpClient,
    json: Json,
) {

    // The host of the base URL is a placeholder: FailoverInterceptor picks the actual server.
    private val service: RadioBrowserService = Retrofit.Builder()
        .baseUrl("https://all.api.radio-browser.info/")
        .client(
            okHttpClient.newBuilder()
                .addInterceptor(FailoverInterceptor(serverDiscovery))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                // Bounds a whole request including the failover attempts.
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        )
        .addConverterFactory(
            json.asConverterFactory("application/json; charset=UTF8".toMediaType())
        )
        .build()
        .create(RadioBrowserService::class.java)

    // Outlives the screens, so that a preload isn't cancelled when the first one goes away.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // The start page loaded at app start; the search screen takes it over.
    @Volatile private var startPage: Pair<SearchOptions, Deferred<List<Station>>>? = null

    // Starts loading the first page of the default search, the one the search screen opens with.
    // The result also tells whether the server is reachable.
    fun preloadStartPage(options: SearchOptions): Deferred<List<Station>> =
        scope.async { fetch(offset = 0, searchTerm = "", options = options) }
            .also { startPage = options to it }

    suspend fun searchStations(
        offset: Int,
        searchTerm: String,
        options: SearchOptions,
    ): List<Station> {
        val preloaded = startPage
        if (offset == 0 && searchTerm.isEmpty() && preloaded?.first == options) {
            // Used once: later searches should get fresh results.
            startPage = null
            // A failed preload is retried below.
            runCatchingCancellable { preloaded.second.await() }.onSuccess { return it }
        }
        return fetch(offset, searchTerm, options)
    }

    private suspend fun fetch(
        offset: Int,
        searchTerm: String,
        options: SearchOptions,
    ): List<Station> = withContext(Dispatchers.IO) {
        val term = searchTerm.trim().lowercase()
        val name = if (options.searchMode == SearchMode.NAME && term.isNotEmpty()) term else null
        val tag = if (options.searchMode == SearchMode.TAG && term.isNotEmpty()) term else null
        val countryCode = options.country.ifBlank { null }
        val isHttps = when {
            options.isHttpsOnly -> "true"
            else -> null
        }
        service.searchStations(
            name = name,
            tag = tag,
            countrycode = countryCode,
            order = options.sortOrder.apiValue,
            reverse = options.reverse,
            hidebroken = options.hidebroken,
            isHttps = isHttps,
            bitrateMin = options.bitrateMin,
            limit = PAGE_SIZE,
            offset = offset,
        ).map { it.toDomain() }
    }


    suspend fun getCountries(): List<Country> = withContext(Dispatchers.IO) {
        service.getCountries()
            .filter { it.name.isNotBlank() }
            .map { it.toDomain() }
            .sortedBy { it.name }
    }


    suspend fun vote(uuid: String): Result<VoteResultDto> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable { service.voteForStation(uuid) }
        }

    // Counts a click for the station. Best effort: playback doesn't depend on it.
    suspend fun reportClick(uuid: String) {
        withContext(Dispatchers.IO) {
            runCatchingCancellable { service.logStationClick(uuid) }
        }
    }
}
