package org.pecha.app.core.notifications.permission

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface PermissionModule {
    @Binds fun notificationStatus(impl: AndroidNotificationStatus): NotificationStatus
}
