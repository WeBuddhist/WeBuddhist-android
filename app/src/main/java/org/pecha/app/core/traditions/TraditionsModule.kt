package org.pecha.app.core.traditions

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.network.ApiV1
import org.pecha.app.feature.auth.data.AndroidConnectivity
import retrofit2.Retrofit

private val Context.traditionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "traditions_cache")

/** The last codes and tags per account. Moves into the screen cache once C.1 builds it. */
class DataStoreTraditionsCache(context: Context) : TraditionsCache {
    private val store = context.applicationContext.traditionsDataStore

    override suspend fun read(key: String): String? = store.data.first()[stringPreferencesKey(key)]

    override suspend fun save(key: String, value: String) {
        store.edit { it[stringPreferencesKey(key)] = value }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object TraditionsModule {
    @Provides
    @Singleton
    fun traditionsApi(@ApiV1 retrofit: Retrofit): TraditionsApi = retrofit.create(TraditionsApi::class.java)

    @Provides
    @Singleton
    fun userTraditions(
        @ApplicationContext context: Context,
        api: TraditionsApi,
        auth: AuthService,
        @AppScope scope: CoroutineScope,
    ): UserTraditions = UserTraditions(
        remote = ApiTraditionsRemote(api),
        cache = DataStoreTraditionsCache(context),
        session = auth.state,
        backOnline = AndroidConnectivity(context).backOnline(),
        scope = scope,
    ).also { it.start() }
}
