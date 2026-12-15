package org.pecha.app.feature.auth

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.auth.AuthPrefs
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.FirebaseSignIn
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.network.ApiV1
import org.pecha.app.feature.auth.data.AccountApi
import org.pecha.app.feature.auth.data.AndroidConnectivity
import org.pecha.app.feature.auth.data.ApiAccountDeleter
import org.pecha.app.feature.auth.data.ApiCustomTokenSource
import org.pecha.app.feature.auth.data.FirebaseAuthGatewayImpl
import org.pecha.app.feature.auth.data.FirebaseSignInImpl
import org.pecha.app.feature.auth.data.AuthServiceSignIn
import org.pecha.app.feature.auth.domain.AuthController
import org.pecha.app.feature.auth.domain.SignInController
import org.pecha.app.feature.onboarding.data.OnboardingApi
import org.pecha.app.feature.onboarding.data.hasSeenOnboarding
import org.pecha.app.feature.onboarding.domain.OnboardingStatus
import org.pecha.app.feature.auth.domain.LiveUpdatesSession
import org.pecha.app.feature.auth.domain.SignOutHook
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthFeatureModule {
    /** Features add theirs with `@Provides @IntoSet fun …(): SignOutHook`. Empty until the first does. */
    @Multibinds
    abstract fun signOutHooks(): Set<SignOutHook>

    companion object {
        @Provides
        @Singleton
        fun firebaseSignIn(@ApplicationContext context: Context): FirebaseSignIn = FirebaseSignInImpl(context)

        @Provides
        @Singleton
        fun accountApi(@ApiV1 retrofit: Retrofit): AccountApi = retrofit.create(AccountApi::class.java)

        @Provides
        @Singleton
        fun liveUpdatesSession(
            @ApplicationContext context: Context,
            api: AccountApi,
            @AppScope scope: CoroutineScope,
        ): LiveUpdatesSession? = FirebaseAuthGatewayImpl.createOrNull(context)?.let { LiveUpdatesSession(ApiCustomTokenSource(api), it, scope) }

        @Provides
        @Singleton
        fun signInController(auth: AuthService, prefs: AuthPrefs, @AppScope scope: CoroutineScope): SignInController =
            SignInController(AuthServiceSignIn(auth, prefs, scope), scope)

        @Provides
        @Singleton
        fun onboardingApi(@ApiV1 retrofit: Retrofit): OnboardingApi = retrofit.create(OnboardingApi::class.java)

        /** Started here: it follows the session from the first launch on. */
        @Provides
        @Singleton
        fun onboardingStatus(api: OnboardingApi, auth: AuthService, @AppScope scope: CoroutineScope): OnboardingStatus =
            OnboardingStatus({ api.status().hasSeenOnboarding() }, auth.state, scope).also { it.start() }

        @Provides
        @Singleton
        fun authController(
            @ApplicationContext context: Context,
            auth: AuthService,
            prefs: AuthPrefs,
            api: AccountApi,
            hooks: Set<@JvmSuppressWildcards SignOutHook>,
            liveUpdates: LiveUpdatesSession?,
            @AppScope scope: CoroutineScope,
        ): AuthController = AuthController(auth, prefs, ApiAccountDeleter(api), hooks, AndroidConnectivity(context), liveUpdates, scope)
    }
}
