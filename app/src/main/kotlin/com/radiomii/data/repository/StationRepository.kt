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
import kotlinx.coroutines.Dispatchers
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
                // Bounds a whole request including the failover attempts, e.g. for the splash screen.
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        )
        .addConverterFactory(
            json.asConverterFactory("application/json; charset=UTF8".toMediaType())
        )
        .build()
        .create(RadioBrowserService::class.java)

    private var initialCache: Pair<SearchRequestKey, List<Station>>? = null

    private data class SearchRequestKey(
        val searchTerm: String,
        val options: SearchOptions
    )

    suspend fun searchStations(
        offset: Int,
        searchTerm: String,
        options: SearchOptions,
    ): List<Station> = withContext(Dispatchers.IO) {
        if (offset == 0) {
            val key = SearchRequestKey(searchTerm, options)
            val cached = initialCache
            if (cached != null && cached.first == key) {
                initialCache = null // Consume once
                return@withContext cached.second
            }
        }

        val term = searchTerm.trim().lowercase()
        val name = if (options.searchMode == SearchMode.NAME && term.isNotEmpty()) term else null
        val tag = if (options.searchMode == SearchMode.TAG && term.isNotEmpty()) term else null
        val countryCode = options.country.ifBlank { null }
        val isHttps = when {
            options.isHttpsOnly -> "true"
            else -> null
        }
        val result = service.searchStations(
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

        if (offset == 0) {
            initialCache = SearchRequestKey(searchTerm, options) to result
        }

        result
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
