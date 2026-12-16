package org.pecha.app.core.practice

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.network.ApiV1
import retrofit2.Retrofit

/** The routine and bookmark API, remotes and repositories. */
@Module
@InstallIn(SingletonComponent::class)
object PracticeModule {
    @Provides
    @Singleton
    fun practiceV1Api(@ApiV1 retrofit: Retrofit): PracticeV1Api = retrofit.create(PracticeV1Api::class.java)

    @Provides
    fun routineRemote(v1: PracticeV1Api): RoutineRemote = ApiRoutineRemote(v1)

    @Provides
    fun bookmarksRemote(v1: PracticeV1Api): BookmarksRemote = ApiBookmarksRemote(v1)

    @Provides
    @Singleton
    fun routineRepository(remote: RoutineRemote, store: ScreenCacheStore, auth: AuthService): RoutineRepository =
        RoutineRepository(remote, store, currentUserId = { auth.state.value.userId })

    @Provides
    @Singleton
    fun bookmarksRepository(remote: BookmarksRemote, store: ScreenCacheStore, auth: AuthService): BookmarksRepository =
        BookmarksRepository(remote, store, currentUserId = { auth.state.value.userId })
}

/** The signed-in or guest account's id, as Flutter's `currentUserIdSync`; null when signed out. */
private val SessionState.userId: String?
    get() = when (this) {
        is SessionState.SignedIn -> userId
        is SessionState.GuestAccount -> userId
        else -> null
    }
