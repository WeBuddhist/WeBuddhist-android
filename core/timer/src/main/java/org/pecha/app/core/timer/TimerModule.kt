package org.pecha.app.core.timer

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

/** The timer API, the queue of unsent sessions and the repository. */
@Module
@InstallIn(SingletonComponent::class)
object TimerModule {
    @Provides
    @Singleton
    fun timersV1Api(@ApiV1 retrofit: Retrofit): TimersV1Api = retrofit.create(TimersV1Api::class.java)

    @Provides
    fun timersRemote(v1: TimersV1Api): TimersRemote = ApiTimersRemote(v1)

    /** Holds sessions the server has not recorded: no destructive migration. */
    @Provides
    @Singleton
    fun timersDatabase(@ApplicationContext context: Context): TimersDatabase =
        Room.databaseBuilder(context, TimersDatabase::class.java, "timers.db").build()

    @Provides
    fun pendingTimerStopDao(database: TimersDatabase): PendingTimerStopDao = database.pendingStops()

    @Provides
    @Singleton
    fun timersRepository(remote: TimersRemote, store: ScreenCacheStore, pending: PendingTimerStopDao, auth: AuthService): TimersRepository =
        TimersRepository(remote, store, pending, currentUserId = { auth.state.value.userId })
}

/** The signed-in or guest account's id, as Flutter's `currentUserId`; null when signed out. */
private val SessionState.userId: String?
    get() = when (this) {
        is SessionState.SignedIn -> userId
        is SessionState.GuestAccount -> userId
        else -> null
    }
