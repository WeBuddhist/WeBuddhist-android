package org.pecha.app.notifications

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import org.pecha.app.core.notifications.push.PushRegistration
import org.pecha.app.feature.auth.domain.SignOutHook

/** Push's sign-out step, here because it joins `:feature:auth`'s sign-out hooks with `:core:notifications`. */
@Module
@InstallIn(SingletonComponent::class)
object NotificationsAppModule {
    /**
     * Removes this device's push registration while the session still works,
     * before the signed-out state deletes the FCM token (Flutter
     * `AuthNotifier.logout` → `unregisterForSignOut`). Bounded by its own
     * timeout, and never throws.
     */
    @Provides
    @IntoSet
    fun pushSignOutHook(registration: PushRegistration): SignOutHook = SignOutHook { registration.unregisterForSignOut() }
}
