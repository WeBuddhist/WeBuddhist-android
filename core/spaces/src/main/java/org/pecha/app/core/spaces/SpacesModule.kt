package org.pecha.app.core.spaces

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.network.ApiV1
import org.pecha.app.core.realtime.LiveSignals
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
    @Singleton
    fun spacesRepository(remote: SpacesRemote, store: ScreenCacheStore, live: LiveSignals, auth: AuthService): SpacesRepository =
        SpacesRepository(remote, store, live, currentUserId = { auth.state.value.userId })

    @Provides
    @Singleton
    fun postsRepository(remote: PostsRemote, store: ScreenCacheStore, live: LiveSignals, auth: AuthService): PostsRepository =
        PostsRepository(remote, store, live, currentUserId = { auth.state.value.userId })

    @Provides
    fun accumulatorsRemote(v1: SpacesV1Api): AccumulatorsRemote = ApiAccumulatorsRemote(v1)

    @Provides
    @Singleton
    fun accumulatorsRepository(remote: AccumulatorsRemote, store: ScreenCacheStore, auth: AuthService): AccumulatorsRepository =
        AccumulatorsRepository(remote, store, currentUserId = { auth.state.value.userId })
}

/** The signed-in or guest account's id, as Flutter's `currentUserIdSync`; null when signed out. */
private val SessionState.userId: String?
    get() = when (this) {
        is SessionState.SignedIn -> userId
        is SessionState.GuestAccount -> userId
        else -> null
    }
