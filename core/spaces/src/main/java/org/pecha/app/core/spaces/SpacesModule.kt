package org.pecha.app.core.spaces

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.network.ApiV1
import org.pecha.app.core.network.ApiV2
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object SpacesModule {
    @Provides
    @Singleton
    fun spacesV1Api(@ApiV1 retrofit: Retrofit): SpacesV1Api = retrofit.create(SpacesV1Api::class.java)

    @Provides
    @Singleton
    fun spacesV2Api(@ApiV2 retrofit: Retrofit): SpacesV2Api = retrofit.create(SpacesV2Api::class.java)

    @Provides
    fun spacesRemote(v1: SpacesV1Api, v2: SpacesV2Api): SpacesRemote = ApiSpacesRemote(v1, v2)

    @Provides
    fun postsRemote(v1: SpacesV1Api): PostsRemote = ApiPostsRemote(v1)

    @Provides
    fun accumulatorsRemote(v1: SpacesV1Api): AccumulatorsRemote = ApiAccumulatorsRemote(v1)
}
