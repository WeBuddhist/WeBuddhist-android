package org.pecha.app.core.reader

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.library.LibraryRepository
import org.pecha.app.core.network.ApiV1
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object ReaderModule {
    @Provides
    @Singleton
    fun userSettingsApi(@ApiV1 retrofit: Retrofit): UserSettingsApi = retrofit.create(UserSettingsApi::class.java)

    @Provides
    fun userSettingsRemote(api: UserSettingsApi): UserSettingsRemote = ApiUserSettingsRemote(api)

    @Provides
    fun readerSettingsRemote(library: LibraryRepository): ReaderSettingsRemote = LibraryReaderSettingsRemote(library)
}
