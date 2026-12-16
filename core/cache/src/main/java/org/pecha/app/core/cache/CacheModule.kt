package org.pecha.app.core.cache

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.di.AppScope

@Module
@InstallIn(SingletonComponent::class)
object CacheModule {
    @Provides
    @Singleton
    fun screenCacheDatabase(@ApplicationContext context: Context): ScreenCacheDatabase =
        Room.databaseBuilder(context, ScreenCacheDatabase::class.java, "screen_cache.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    @Singleton
    fun screenCacheStore(database: ScreenCacheDatabase, @AppScope scope: CoroutineScope): ScreenCacheStore =
        ScreenCacheStore(database.screenCache(), scope)
}
