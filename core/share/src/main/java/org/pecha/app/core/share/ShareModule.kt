package org.pecha.app.core.share

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.network.ApiV1
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object ShareModule {
    @Provides
    @Singleton
    fun shareApi(@ApiV1 retrofit: Retrofit): ShareApi = retrofit.create(ShareApi::class.java)

    @Provides
    @Singleton
    fun shareUrlService(api: ShareApi): ShareUrlService = ShareUrlService(ShareUrlRemote(api))

    @Provides
    @Singleton
    fun appShareService(urls: ShareUrlService): AppShareService = AppShareService(urls)

    @Provides
    @Singleton
    fun shareCountService(api: ShareApi): ShareCountService = RemoteShareCountService(ShareCountRemote(api))

    @Provides
    @Singleton
    fun shareCounts(service: ShareCountService, @AppScope scope: CoroutineScope): ShareCounts = ShareCounts(service, scope)
}
