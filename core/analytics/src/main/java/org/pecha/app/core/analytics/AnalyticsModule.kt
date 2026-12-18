package org.pecha.app.core.analytics

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import org.pecha.app.core.analytics.screens.ScreenListener

@Module
@InstallIn(SingletonComponent::class)
abstract class AnalyticsModule {
    /** The backends that want screen names; may be empty. */
    @Multibinds
    abstract fun screenListeners(): Set<ScreenListener>
}
