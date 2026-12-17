package org.pecha.app.core.reader

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import org.pecha.app.core.l10n.L10nController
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

    /**
     * The chant picks are tied to the content language. Android has no
     * content-language setting yet (Flutter `content_language`), so the app
     * language stands in until one is ported.
     */
    @Provides
    @Singleton
    fun readerSettingsStore(@ApplicationContext context: Context, l10n: L10nController): ReaderSettingsStore =
        ReaderSettingsStore(context.applicationContext.readerSettingsDataStore) {
            // The default until the saved language is read.
            l10n.ensureInitialized()
            l10n.language.value
        }

    @Provides
    fun flutterReaderSettingsImport(store: ReaderSettingsStore): FlutterReaderSettingsImport = store
}

private val Context.readerSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = ReaderSettingsStore.NAME)
