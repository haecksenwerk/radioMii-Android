package com.radiomii.di

import com.radiomii.data.player.PlaybackState
import com.radiomii.data.player.PlaybackStateHolder
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PlayerModule {

    @Binds
    abstract fun bindPlaybackState(holder: PlaybackStateHolder): PlaybackState
}
