package org.pecha.app.core.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.pecha.app.core.theme.DataStoreThemeModeStore
import org.pecha.app.core.theme.NativeNightMode
import org.pecha.app.core.theme.ThemeModeController
import org.pecha.app.core.theme.ThemeModeStore

/** A scope that lives as long as the app, for work that outlives a screen. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AppScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    @AppScope
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Provides
    @Singleton
    fun themeModeStore(@ApplicationContext context: Context): ThemeModeStore = DataStoreThemeModeStore(context)

    @Provides
    @Singleton
    fun themeModeController(
        @ApplicationContext context: Context,
        @AppScope scope: CoroutineScope,
        store: ThemeModeStore,
    ): ThemeModeController = ThemeModeController(
        store = store,
        scope = scope,
        applyNative = { NativeNightMode.apply(context, it) },
    )
}
