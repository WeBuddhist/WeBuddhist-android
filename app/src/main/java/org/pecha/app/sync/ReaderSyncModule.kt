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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.di.AppScope
import org.pecha.app.core.l10n.L10nController
import org.pecha.app.core.network.AndroidConnectivity
import org.pecha.app.core.reader.ReaderSettingsStore
import org.pecha.app.core.reader.ReaderSettingsSync
import org.pecha.app.core.reader.UserSettingsRemote
import org.pecha.app.feature.auth.domain.SignOutHook

/** The reader settings sync, here because it joins `:feature:auth`'s sign-out hooks with `:core:reader`. */
@Module
@InstallIn(SingletonComponent::class)
object ReaderSyncModule {
    @Provides
    @Singleton
    fun readerSettingsSync(remote: UserSettingsRemote, store: ReaderSettingsStore, @AppScope scope: CoroutineScope): ReaderSettingsSync =
        ReaderSettingsSync(remote = remote, local = store, marks = store, scope = scope)

    @Provides
    @Singleton
    fun readerSync(
        @ApplicationContext context: Context,
        auth: AuthService,
        l10n: L10nController,
        store: ReaderSettingsStore,
        sync: ReaderSettingsSync,
        @AppScope scope: CoroutineScope,
    ): ReaderSync = ReaderSync(
        // A guest account does not sync, as in Flutter (`isLoggedIn && !isGuest`).
        signedIn = auth.state.filter { it != SessionState.Loading }.map { (it as? SessionState.SignedIn)?.userId },
        language = l10n.language,
        awaitLanguage = l10n::ensureInitialized,
        changes = store.syncedChanges,
        backOnline = AndroidConnectivity(context).backOnline(),
        setSignedIn = sync::setSignedIn,
        syncLayoutLanguage = { store.syncLayoutLanguage(it) },
        onLocalChanged = sync::onLocalChanged,
        onReconnected = sync::onReconnected,
        scope = scope,
    )

    /** Saves a pending reader settings change while the session still works. A deleted account has no server to save to. */
    @Provides
    @IntoSet
    fun readerSignOutHook(sync: ReaderSettingsSync): SignOutHook = SignOutHook { accountDeleted ->
        if (!accountDeleted) sync.flushBeforeSignOut()
    }
}
