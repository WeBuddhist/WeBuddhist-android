package org.pecha.app.core.realtime

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** [RealtimeSession] comes from `:feature:auth`, which owns the Firebase live-updates session. */
@Module
@InstallIn(SingletonComponent::class)
object RealtimeModule {
    @Provides
    @Singleton
    fun liveSignals(@ApplicationContext context: Context, session: RealtimeSession): LiveSignals =
        LiveSignals(FirestoreRealtimeSignals.createOrNull(context), session)
}
