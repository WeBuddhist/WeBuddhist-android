package org.pecha.app.core.theme

import android.content.Context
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
object ThemeModule {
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
