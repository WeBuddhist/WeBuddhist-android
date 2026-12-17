package org.pecha.app.core.library

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.network.LibraryApi
import retrofit2.Retrofit

/** The library API, its remote and the repository, one per process: its memory of loaded texts is shared. */
@Module
@InstallIn(SingletonComponent::class)
object LibraryModule {
    @Provides
    @Singleton
    fun libraryV2Api(@LibraryApi retrofit: Retrofit): LibraryV2Api = retrofit.create(LibraryV2Api::class.java)

    @Provides
    fun libraryRemote(api: LibraryV2Api): LibraryRemote = ApiLibraryRemote(api)

    @Provides
    @Singleton
    fun libraryRepository(remote: LibraryRemote, @AppScope scope: CoroutineScope): LibraryRepository = LibraryRepository(remote, scope)
}
