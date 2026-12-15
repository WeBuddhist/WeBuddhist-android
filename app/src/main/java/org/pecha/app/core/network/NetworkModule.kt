package org.pecha.app.core.network

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.pecha.app.BuildConfig
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Qualifier @Retention(AnnotationRetention.BINARY) annotation class ApiV1

@Qualifier @Retention(AnnotationRetention.BINARY) annotation class ApiV2

@Qualifier @Retention(AnnotationRetention.BINARY) annotation class LibraryApi

/**
 * HTTP clients, ported from Flutter `core_providers.dart` / `dio_client.dart`.
 *
 * - **API** (`BASE_API_URL`, `/api/v1`, and its `/api/v2` twin): one OkHttp
 *   client; interceptors from outermost: errors → timezone → auth → network
 *   retry → logging. 30 s timeouts.
 * - **Library** (`LIBRARY_API_URL`): `X-API-Key`, no auth, no retry.
 *
 * The GET cache Flutter's `CacheInterceptor` adds is not ported yet (see
 * the core foundation plan).
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    private const val TIMEOUT_SECONDS = 30L

    /** Lenient, so a missing or extra field never crashes a screen (CLAUDE.md: defensive DTOs). */
    @Provides
    @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        isLenient = true
    }

    @Provides
    @Singleton
    fun tokenProvider(): TokenProvider = NoTokens

    @Provides
    @Singleton
    fun apiClient(tokens: TokenProvider): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .addInterceptor(ErrorInterceptor())
        .addInterceptor(TimezoneInterceptor())
        .addInterceptor(AuthInterceptor(tokens))
        .addInterceptor(NetworkRetryInterceptor())
        .addInterceptor(logging())
        .build()

    @Provides
    @Singleton
    @ApiV1
    fun v1(client: OkHttpClient, json: Json): Retrofit = retrofit(apiBaseV1(), client, json)

    @Provides
    @Singleton
    @ApiV2
    fun v2(client: OkHttpClient, json: Json): Retrofit = retrofit(apiBaseV2(), client, json)

    @Provides
    @Singleton
    @LibraryApi
    fun library(json: Json): Retrofit {
        val key = BuildConfig.LIBRARY_API_KEY
        val client = OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .addInterceptor(ErrorInterceptor())
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(if (key.isEmpty()) request else request.newBuilder().header("X-API-Key", key).build())
            }
            .addInterceptor(logging())
            .build()
        val base = BuildConfig.LIBRARY_API_URL.ifBlank { "https://library.webuddhist.com" }
        return retrofit(base, client, json)
    }

    /** `BASE_API_URL`, which ends in `/api/v1`, as a Retrofit base. */
    fun apiBaseV1(base: String = BuildConfig.BASE_API_URL): String = base.trimEnd('/') + "/"

    /** The `/api/v2` twin of `BASE_API_URL`. */
    fun apiBaseV2(base: String = BuildConfig.BASE_API_URL): String {
        val v1 = base.trimEnd('/')
        require(v1.endsWith("/api/v1")) { "BASE_API_URL must end in /api/v1, got '$base'" }
        return v1.removeSuffix("/api/v1") + "/api/v2/"
    }

    private fun retrofit(base: String, client: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        .baseUrl(base.trimEnd('/') + "/")
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    /** Method, path, status and time in debug builds; tokens and keys masked. Nothing in release. */
    private fun logging() = HttpLoggingInterceptor().apply {
        level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
        redactHeader("Authorization")
        redactHeader("X-API-Key")
    }
}
