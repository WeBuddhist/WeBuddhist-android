package org.pecha.app.core.deeplink

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DeepLinkModule {
    /** One for the app: links that come before the activity's navigation wait in it. */
    @Provides
    @Singleton
    fun deepLinks(): DeepLinks = DeepLinks()
}
