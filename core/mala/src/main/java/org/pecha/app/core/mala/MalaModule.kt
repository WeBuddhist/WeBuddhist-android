package org.pecha.app.core.mala

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.network.AndroidConnectivity
import org.pecha.app.core.network.ApiV1
import org.pecha.app.core.network.ApiV2
import retrofit2.Retrofit

/** The mala API, remotes, the counts' database and sync engine, and the repositories. */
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

    /** Holds counts the server may not have yet: no destructive migration. */
    @Provides
    @Singleton
    fun malaDatabase(@ApplicationContext context: Context): MalaDatabase =
        Room.databaseBuilder(context, MalaDatabase::class.java, "mala.db").build()

    @Provides
    @Singleton
    fun malaCountStore(counts: MalaCountDao, groups: GroupMalaCountDao): MalaCountStore = MalaCountStore(counts, groups)

    @Provides
    fun malaCountDao(database: MalaDatabase): MalaCountDao = database.counts()

    @Provides
    fun groupMalaCountDao(database: MalaDatabase): GroupMalaCountDao = database.groupCounts()

    @Provides
    @Singleton
    fun malaSyncEngine(
        counts: MalaCountStore,
        remote: MalaRemote,
        auth: AuthService,
        @AppScope scope: CoroutineScope,
        @ApplicationContext context: Context,
    ): MalaSyncEngine = MalaSyncEngine(
        counts,
        remote,
        currentUserId = { auth.state.value.userId },
        scope = scope,
        backOnline = AndroidConnectivity(context).backOnline(),
    )

    @Provides
    @Singleton
    fun malaRepository(remote: MalaRemote, store: ScreenCacheStore, counts: MalaCountStore, auth: AuthService): MalaRepository =
        MalaRepository(remote, store, counts, currentUserId = { auth.state.value.userId })

    @Provides
    @Singleton
    fun spaceMantraRepository(remote: SpaceMantraRemote, appearance: MalaAppearanceRemote): SpaceMantraRepository =
        SpaceMantraRepository(remote, appearance)
}

/** The signed-in or guest account's id, as Flutter's `currentUserId`; null when signed out. */
private val SessionState.userId: String?
    get() = when (this) {
        is SessionState.SignedIn -> userId
        is SessionState.GuestAccount -> userId
        else -> null
    }
