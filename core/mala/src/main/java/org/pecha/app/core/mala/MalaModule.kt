package org.pecha.app.core.mala

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.network.ApiV1
import org.pecha.app.core.network.ApiV2
import retrofit2.Retrofit

/** The mala API and remotes. The counts' storage and sync come in step 9. */
@Module
@InstallIn(SingletonComponent::class)
object MalaModule {
    @Provides
    @Singleton
    fun malaV1Api(@ApiV1 retrofit: Retrofit): MalaV1Api = retrofit.create(MalaV1Api::class.java)

    @Provides
    @Singleton
    fun malaV2Api(@ApiV2 retrofit: Retrofit): MalaV2Api = retrofit.create(MalaV2Api::class.java)

    @Provides
    fun malaRemote(v1: MalaV1Api, v2: MalaV2Api): MalaRemote = ApiMalaRemote(v1, v2)

    @Provides
    fun malaAppearanceRemote(v2: MalaV2Api): MalaAppearanceRemote = ApiMalaAppearanceRemote(v2)

    @Provides
    fun spaceMantraRemote(v2: MalaV2Api): SpaceMantraRemote = ApiSpaceMantraRemote(v2)
}
