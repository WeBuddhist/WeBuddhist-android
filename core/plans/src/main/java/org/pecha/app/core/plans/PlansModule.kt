package org.pecha.app.core.plans

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.network.ApiV1
import retrofit2.Retrofit

/** The plan and series API, remotes, the queues of unsent actions and the repositories. */
@Module
@InstallIn(SingletonComponent::class)
object PlansModule {
    @Provides
    @Singleton
    fun plansV1Api(@ApiV1 retrofit: Retrofit): PlansV1Api = retrofit.create(PlansV1Api::class.java)

    @Provides
    @Singleton
    fun seriesV1Api(@ApiV1 retrofit: Retrofit): SeriesV1Api = retrofit.create(SeriesV1Api::class.java)

    @Provides
    fun plansRemote(v1: PlansV1Api): PlansRemote = ApiPlansRemote(v1)

    @Provides
    fun seriesRemote(v1: SeriesV1Api): SeriesRemote = ApiSeriesRemote(v1)

    @Provides
    fun userPlansRemote(v1: PlansV1Api): UserPlansRemote = ApiUserPlansRemote(v1)

    /** Holds what the user did and the server has not confirmed: no destructive migration. */
    @Provides
    @Singleton
    fun plansDatabase(@ApplicationContext context: Context): PlansDatabase =
        Room.databaseBuilder(context, PlansDatabase::class.java, "plans.db").build()

    @Provides
    fun pendingPlanActionDao(database: PlansDatabase): PendingPlanActionDao = database.pendingPlanActions()

    @Provides
    fun pendingSeriesEnrollmentDao(database: PlansDatabase): PendingSeriesEnrollmentDao = database.pendingSeriesEnrollments()

    @Provides
    @Singleton
    fun seriesRepository(remote: SeriesRemote, store: ScreenCacheStore, pending: PendingSeriesEnrollmentDao, auth: AuthService): SeriesRepository =
        SeriesRepository(remote, store, pending, currentUserId = { auth.state.value.userId })

    @Provides
    @Singleton
    fun plansRepository(remote: PlansRemote, store: ScreenCacheStore): PlansRepository = PlansRepository(remote, store)

    @Provides
    @Singleton
    fun userPlansRepository(
        remote: UserPlansRemote,
        store: ScreenCacheStore,
        pending: PendingPlanActionDao,
        plans: PlansRepository,
        auth: AuthService,
    ): UserPlansRepository = UserPlansRepository(remote, store, pending, plans, currentUserId = { auth.state.value.userId })
}

/** The signed-in or guest account's id, as Flutter's `currentUserId`; null when signed out. */
private val SessionState.userId: String?
    get() = when (this) {
        is SessionState.SignedIn -> userId
        is SessionState.GuestAccount -> userId
        else -> null
    }
