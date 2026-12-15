package org.pecha.app.feature.onboarding

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.network.ApiV1
import org.pecha.app.feature.onboarding.data.OnboardingApi
import org.pecha.app.feature.onboarding.data.hasSeenOnboarding
import org.pecha.app.feature.onboarding.domain.OnboardingStatus
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object OnboardingModule {
    @Provides
    @Singleton
    fun onboardingApi(@ApiV1 retrofit: Retrofit): OnboardingApi = retrofit.create(OnboardingApi::class.java)

    /** Started here: it follows the session from the first launch on. */
    @Provides
    @Singleton
    fun onboardingStatus(api: OnboardingApi, auth: AuthService, @AppScope scope: CoroutineScope): OnboardingStatus =
        OnboardingStatus({ api.status().hasSeenOnboarding() }, auth.state, scope).also { it.start() }
}
