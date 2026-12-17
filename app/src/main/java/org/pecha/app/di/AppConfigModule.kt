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
    )
}
