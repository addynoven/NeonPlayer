package com.lostf1sh.pixelplayeross.di

import com.lostf1sh.pixelplayeross.data.database.PixelPlayerDatabase
import com.lostf1sh.pixelplayeross.data.resume.SongResumeDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Hilt bindings for NeonPlayer's own classes. */
@Module
@InstallIn(SingletonComponent::class)
object NeonModule {
    @Singleton
    @Provides
    fun provideSongResumeDao(database: PixelPlayerDatabase): SongResumeDao = database.songResumeDao()
}
