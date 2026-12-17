package org.pecha.app.sync

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs the reader settings sync for the whole app session (Flutter
 * `readerSettingsSyncProvider` and `readerLayoutLanguageGuardProvider`,
 * watched from `MyApp`):
 *
 * - [signedIn] is the account signed in, or null for a guest or nobody;
 *   each change goes to [setSignedIn].
 * - [language]: the event, chant and plan picks made under another
 *   language are dropped, at start and on each change ([syncLayoutLanguage]).
 *   Only after [awaitLanguage]: until the saved language is read, [language]
 *   holds the default, and checking it would drop the picks of anyone not
 *   reading in it.
 * - A synced setting changed ([changes]): [onLocalChanged].
 * - The device is [backOnline]: [onReconnected].
 *
 * The save before sign-out is a `SignOutHook` ([ReaderSyncModule]).
 */
class ReaderSync(
    private val signedIn: Flow<String?>,
    private val language: Flow<String>,
    private val awaitLanguage: suspend () -> Unit,
    private val changes: Flow<Unit>,
    private val backOnline: Flow<Unit>,
    private val setSignedIn: (String?) -> Unit,
    private val syncLayoutLanguage: suspend (String) -> Unit,
    private val onLocalChanged: () -> Unit,
    private val onReconnected: () -> Unit,
    private val scope: CoroutineScope,
) {
    private var started = false

    /** Call once, at app start. */
    fun start() {
        if (started) return
        started = true
        scope.launch { signedIn.distinctUntilChanged().collect(setSignedIn) }
        scope.launch {
            awaitLanguage()
            language.distinctUntilChanged().collect {
                try {
                    syncLayoutLanguage(it)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Checking the reader picks' language failed: ${e.javaClass.simpleName}")
                }
            }
        }
        scope.launch { changes.collect { onLocalChanged() } }
        scope.launch { backOnline.collect { onReconnected() } }
    }

    private companion object {
        const val TAG = "ReaderSync"
    }
}
