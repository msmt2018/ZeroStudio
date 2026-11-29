package com.zerostudio.idea.settings.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.zerostudio.idea.settings.data.repository.LicensesRepositoryImpl
import com.zerostudio.idea.settings.domain.repository.LicensesRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object LicensesModule {

    @Provides
    @Singleton
    fun provideLicensesRepository(
        @ApplicationContext context: Context,
    ): LicensesRepository = LicensesRepositoryImpl(context)
}
