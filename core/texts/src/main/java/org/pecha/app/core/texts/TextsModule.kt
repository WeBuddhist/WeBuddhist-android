package org.pecha.app.core.texts

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.library.LibraryRepository

@Module
@InstallIn(SingletonComponent::class)
object TextsModule {
    @Provides
    @Singleton
    fun textRemote(library: LibraryRepository): TextRemote = LibraryTextRemote(library)

    @Provides
    @Singleton
    fun segmentRepository(library: LibraryRepository): LibrarySegmentRepository = LibrarySegmentRepository(library)

    @Provides
    @Singleton
    fun textsRepository(remote: TextRemote, store: ScreenCacheStore, @AppScope scope: CoroutineScope): TextsRepository =
        TextsRepository(remote, store, scope)
}
