package com.zerostudio.idea.settings.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.settings.data.repository.ContributorsRepositoryImpl
import com.zerostudio.idea.settings.domain.repository.ContributorsRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ContributorsModule {

    @Provides
    @Singleton
    fun provideContributorsRepository(
        @ApplicationContext context: Context
    ): ContributorsRepository {
        return ContributorsRepositoryImpl(context)
    }
}