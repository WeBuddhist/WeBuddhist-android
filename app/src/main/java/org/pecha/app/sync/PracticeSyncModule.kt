package org.pecha.app.sync

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.mala.MalaSyncEngine
import org.pecha.app.core.mala.SyncReason
import org.pecha.app.core.network.AndroidConnectivity
import org.pecha.app.core.plans.SeriesRepository
import org.pecha.app.core.plans.UserPlansRepository
import org.pecha.app.core.timer.TimersRepository
import org.pecha.app.feature.auth.domain.AuthController
import org.pecha.app.feature.auth.domain.SignOutHook

/**
 * The practice data syncs, here because they join `:feature:auth` (its
 * sign-out hooks and launch state) with the core data modules, and only the
 * app may see both.
 */
@Module
@InstallIn(SingletonComponent::class)
object PracticeSyncModule {
    @Provides
    @Singleton
    fun practiceSync(
        @ApplicationContext context: Context,
        authController: AuthController,
        auth: AuthService,
        mala: MalaSyncEngine,
        plans: UserPlansRepository,
        series: SeriesRepository,
        timers: TimersRepository,
        @AppScope scope: CoroutineScope,
    ): PracticeSync = PracticeSync(
        ready = authController.ready,
        backOnline = AndroidConnectivity(context).backOnline(),
        startMala = mala::start,
        malaToBackground = mala::onAppBackground,
        queues = listOf(
            "plan actions" to plans::flushPendingPlanActions,
            "series enrolments" to series::flushPendingEnrollments,
            "timer stops" to timers::flushPendingTimerStops,
        ),
        installGuestSignInHook = { auth.beforeGuestSignIn = { mala.flushAfterIdle(SyncReason.GUEST_SIGN_IN) } },
        scope = scope,
    )

    /**
     * Sends the unsent mala counts while the session still works (Flutter
     * `AuthNotifier.logout`). After any sync already running, so a count it
     * missed is not left behind. A deleted account has no server to send to.
     */
    @Provides
    @IntoSet
    fun malaSignOutHook(mala: MalaSyncEngine): SignOutHook = SignOutHook { accountDeleted ->
        if (!accountDeleted) mala.flushAfterIdle(SyncReason.LOGOUT)
    }
}
