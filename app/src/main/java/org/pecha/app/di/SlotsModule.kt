package org.pecha.app.di

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import org.pecha.app.core.navigation.SlotContent

/** Features fill slots with `@Provides @IntoMap @StringKey(slot.key)`. Empty until the first does. */
@Module
@InstallIn(SingletonComponent::class)
abstract class SlotsModule {
    @Multibinds
    abstract fun slotContents(): Map<String, SlotContent<*>>
}
