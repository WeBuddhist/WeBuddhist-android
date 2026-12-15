package org.pecha.app.core.auth

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.pecha.app.core.di.AppConfig
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.network.HttpGetCache
import org.pecha.app.core.network.NetworkModule
import org.pecha.app.core.network.ReactiveAuth
import org.pecha.app.core.network.TokenProvider

@Module
@InstallIn(SingletonComponent::class)
object AuthModule {
    @Provides
    @Singleton
    fun secureValues(@ApplicationContext context: Context): SecureValues = KeystoreSecureValues(context)

    @Provides
    @Singleton
    fun sessionTokenStore(values: SecureValues, config: AppConfig): SessionTokenStore = SecureSessionTokenStore(values, config.environment)

    @Provides
    @Singleton
    fun guestDeviceKeyStore(values: SecureValues): GuestDeviceKeyStore = SecureGuestDeviceKeyStore(values)

    @Provides
    @Singleton
    fun authPrefs(@ApplicationContext context: Context): AuthPrefs = SharedPrefsAuthPrefs(context)

    @Provides
    @Singleton
    fun nonFatals(): NonFatals = NonFatals.Crashlytics

    /** Token calls get their own client: no auth, no retry, 15 s timeouts, as Flutter's token Dio. */
    @Provides
    @Singleton
    fun authTokenApi(json: Json, config: AppConfig): AuthTokenApi {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(NetworkModule.logging(config.debug))
            .build()
        return RetrofitAuthTokenApi(NetworkModule.retrofit(NetworkModule.apiBaseV1(config.baseApiUrl), client, json))
    }

    @Provides
    @Singleton
    fun authService(
        tokens: SessionTokenStore,
        api: AuthTokenApi,
        keys: GuestDeviceKeyStore,
        prefs: AuthPrefs,
        migration: SessionMigration,
        firebase: FirebaseSignIn,
        cache: HttpGetCache,
    ): AuthService = AuthService(tokens, api, keys, prefs, migration, firebase = firebase, onAccountChanged = cache::clearUserScoped)

    @Provides
    fun tokenProvider(auth: AuthService): TokenProvider = auth

    @Provides
    fun reactiveAuth(auth: AuthService): ReactiveAuth = auth
}
