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
import org.pecha.app.BuildConfig
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.migration.AndroidFlutterLegacySource
import org.pecha.app.core.migration.FlutterSessionMigration
import org.pecha.app.core.migration.SharedPrefsMigrationProgress
import org.pecha.app.core.network.NetworkModule
import org.pecha.app.core.network.ReactiveAuth
import org.pecha.app.core.network.TokenProvider
import org.pecha.app.core.l10n.AppLanguageStore
import org.pecha.app.core.theme.ThemeModeStore

@Module
@InstallIn(SingletonComponent::class)
object AuthModule {
    @Provides
    @Singleton
    fun secureValues(@ApplicationContext context: Context): SecureValues = KeystoreSecureValues(context)

    @Provides
    @Singleton
    fun sessionTokenStore(values: SecureValues): SessionTokenStore = SecureSessionTokenStore(values, BuildConfig.ENVIRONMENT)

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
    fun authTokenApi(json: Json): AuthTokenApi {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(NetworkModule.logging())
            .build()
        return RetrofitAuthTokenApi(NetworkModule.retrofit(NetworkModule.apiBaseV1(), client, json))
    }

    @Provides
    @Singleton
    fun flutterSessionMigration(
        @ApplicationContext context: Context,
        values: SecureValues,
        authPrefs: AuthPrefs,
        theme: ThemeModeStore,
        language: AppLanguageStore,
        nonFatals: NonFatals,
    ): FlutterSessionMigration = FlutterSessionMigration(
        source = AndroidFlutterLegacySource(context),
        values = values,
        server = BuildConfig.ENVIRONMENT,
        authPrefs = authPrefs,
        theme = theme,
        language = language,
        progress = SharedPrefsMigrationProgress(context),
        nonFatals = nonFatals,
    )

    @Provides
    @Singleton
    fun authService(
        tokens: SessionTokenStore,
        api: AuthTokenApi,
        keys: GuestDeviceKeyStore,
        prefs: AuthPrefs,
        migration: FlutterSessionMigration,
        firebase: FirebaseSignIn,
    ): AuthService = AuthService(tokens, api, keys, prefs, migration, firebase = firebase)

    @Provides
    fun tokenProvider(auth: AuthService): TokenProvider = auth

    @Provides
    fun reactiveAuth(auth: AuthService): ReactiveAuth = auth
}
