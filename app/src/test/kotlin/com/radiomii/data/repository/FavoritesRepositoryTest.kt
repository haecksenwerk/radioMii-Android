package com.radiomii.data.repository

import androidx.datastore.core.DataStoreFactory
import app.cash.turbine.test
import com.radiomii.data.prefs.FavoritesData
import com.radiomii.data.prefs.FavoritesDataStore
import com.radiomii.data.prefs.FavoritesSerializer
import com.radiomii.domain.error.GlobalError
import com.radiomii.domain.error.GlobalErrorManager
import com.radiomii.domain.model.Station
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesRepositoryTest {

    private lateinit var testScope: TestScope
    private lateinit var tempFile: File
    private lateinit var repository: FavoritesRepository
    private val errors = GlobalErrorManager()

    private fun station(id: String) = Station(stationuuid = id, name = "Station $id", url = "https://example.com/$id")

    @Before
    fun setUp() {
        testScope = TestScope(UnconfinedTestDispatcher())
        tempFile = File.createTempFile("favorites_repo_test_", ".json").also {
            it.delete()
            it.deleteOnExit()
        }
        val dataStore = DataStoreFactory.create(
            serializer = FavoritesSerializer,
            scope = testScope.backgroundScope,
            produceFile = { tempFile },
        )
        repository = FavoritesRepository(FavoritesDataStore(dataStore), errors, testScope.backgroundScope)
    }

    @After
    fun tearDown() {
        tempFile.delete()
    }

    @Test
    fun `adding beyond the limit tells the user and keeps the list`() = testScope.runTest {
        repository.replaceAll(FavoritesData(stations = (1..500).map { station("s$it") }))

        errors.errorEvent.test {
            repository.addFavorite(station("one-too-many"))
            assertEquals(GlobalError.FAVORITES_LIMIT, awaitItem())
        }
        assertEquals(500, repository.favoritesFlow.first().size)
    }

    @Test
    fun `held data follows the stored favorites`() = testScope.runTest {
        repository.addFavorite(station("a"))

        assertEquals(listOf("a"), repository.data.first { it != null }?.stations?.map { it.stationuuid })
        assertEquals(listOf("a"), repository.favorites.first { it.isNotEmpty() }.map { it.stationuuid })
    }

    @Test
    fun `adding below the limit raises no error`() = testScope.runTest {
        errors.errorEvent.test {
            repository.addFavorite(station("a"))
            expectNoEvents()
        }
        assertEquals(1, repository.favoritesFlow.first().size)
    }
}
