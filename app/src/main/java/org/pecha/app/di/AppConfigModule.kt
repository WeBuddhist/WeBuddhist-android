package org.pecha.app.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.BuildConfig
import org.pecha.app.R
import org.pecha.app.core.di.AppConfig

/** The build's settings for the library modules, from `:app`'s `BuildConfig` and google-services resources. */
@Module
@InstallIn(SingletonComponent::class)
object AppConfigModule {
    @Provides
    @Singleton
    fun appConfig(@ApplicationContext context: Context): AppConfig = AppConfig(
        environment = BuildConfig.ENVIRONMENT,
        baseApiUrl = BuildConfig.BASE_API_URL,
        libraryApiUrl = BuildConfig.LIBRARY_API_URL,
        libraryApiKey = BuildConfig.LIBRARY_API_KEY,
        libraryChantsTagId = BuildConfig.LIBRARY_CHANTS_TAG_ID,
        learnTabEnabled = BuildConfig.LEARN_TAB_ENABLED.equals("true", ignoreCase = true),
        debug = BuildConfig.DEBUG,
        googleWebClientId = context.getString(R.string.default_web_client_id),
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        posthogApiKey = BuildConfig.POSTHOG_API_KEY,
        posthogHost = BuildConfig.POSTHOG_HOST.ifBlank { "https://us.i.posthog.com" },
        posthogEnabled = envFlag(BuildConfig.POSTHOG_ENABLED, orWhenBlank = BuildConfig.POSTHOG_API_KEY.isNotBlank()),
        clarityProjectId = BuildConfig.CLARITY_PROJECT_ID,
        clarityEnabled = envFlag(BuildConfig.CLARITY_ENABLED, orWhenBlank = BuildConfig.CLARITY_PROJECT_ID.isNotBlank()),
    )

    /** An env on/off flag, as Flutter's `Env` reads it: `true` in any case is on; a blank flag falls back. */
    private fun envFlag(flag: String, orWhenBlank: Boolean) = if (flag.isBlank()) orWhenBlank else flag.equals("true", ignoreCase = true)
}
