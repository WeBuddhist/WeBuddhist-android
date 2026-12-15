package org.pecha.app.core.l10n

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.l10n.tolgee.FileTolgeeCache
import org.pecha.app.core.l10n.tolgee.TolgeeCdn
import org.pecha.app.core.l10n.tolgee.TolgeeService

@Module
@InstallIn(SingletonComponent::class)
object L10nModule {
    @Provides
    @Singleton
    fun appLanguageStore(@ApplicationContext context: Context): AppLanguageStore = DataStoreAppLanguageStore(context)

    @Provides
    @Singleton
    fun l10nController(
        @ApplicationContext context: Context,
        store: AppLanguageStore,
        @AppScope scope: CoroutineScope,
    ): L10nController {
        // Its own client: the CDN is public, so no auth, and none of the API's interceptors.
        val cdn = TolgeeCdn(
            OkHttpClient.Builder().callTimeout(TolgeeCdn.TIMEOUT_SECONDS, TimeUnit.SECONDS).build(),
        )
        val tolgee = TolgeeService(fetch = cdn::fetch, cache = FileTolgeeCache(File(context.filesDir, "tolgee")))
        return L10nController(store, BundledStrings(AssetArbSource(context.assets)), tolgee, scope)
    }
}
