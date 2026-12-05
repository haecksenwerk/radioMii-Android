@file:Suppress("unused")

package com.radiomii.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import com.radiomii.data.prefs.FavoritesData
import com.radiomii.data.prefs.FavoritesSerializer
import com.radiomii.data.prefs.HistoryData
import com.radiomii.data.prefs.HistorySerializer
import com.radiomii.domain.error.GlobalError
import com.radiomii.domain.error.GlobalErrorManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
@Suppress("unused", "UnusedDeclaration")
object DataStoreModule {

    // A corrupt favorites file is copied aside before it gets replaced by an empty one.
    @Provides
    @Singleton
    @Suppress("unused", "UnusedDeclaration")
    fun provideFavoritesDataStore(
        @ApplicationContext context: Context,
        globalErrorManager: GlobalErrorManager,
    ): DataStore<FavoritesData> {
        val file = context.dataStoreFile("favorites.json")
        return DataStoreFactory.create(
            serializer = FavoritesSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler {
                // If copying fails, this throws and the original file stays untouched.
                file.copyTo(File(file.path + ".corrupt-" + System.currentTimeMillis()))
                globalErrorManager.emitError(GlobalError.FAVORITES_CORRUPTED)
                FavoritesData()
            },
            produceFile = { file },
        )
    }

    // The history is not worth an error message: a corrupt file is replaced by an empty one.
    @Provides
    @Singleton
    @Suppress("unused", "UnusedDeclaration")
    fun provideHistoryDataStore(@ApplicationContext context: Context): DataStore<HistoryData> =
        DataStoreFactory.create(
            serializer = HistorySerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { HistoryData() },
            produceFile = { context.dataStoreFile("history.json") },
        )
}
