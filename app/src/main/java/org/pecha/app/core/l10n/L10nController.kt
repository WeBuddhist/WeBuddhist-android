package org.pecha.app.core.l10n

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.pecha.app.core.l10n.tolgee.TolgeeService

/**
 * The app language and its strings. [strings] is what screens read
 * (`LocalWbStrings`); it changes when the language changes or Tolgee
 * publishes new values. Ported from Flutter's `LocaleNotifier` and the
 * Tolgee bootstrap in `main.dart`.
 *
 * Nothing is read until [ensureInitialized], which startup calls after the
 * Flutter move-over so the moved `locale` is the one found.
 */
class L10nController(
    private val store: AppLanguageStore,
    private val bundled: BundledStrings,
    private val tolgee: TolgeeService,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _language = MutableStateFlow(AppLanguages.DEFAULT)
    val language: StateFlow<String> = _language.asStateFlow()

    private val _strings = MutableStateFlow(WbStrings(StringTable(AppLanguages.DEFAULT, emptyList())))
    val strings: StateFlow<WbStrings> = _strings.asStateFlow()

    /** An explicit choice beats a startup read still in flight. */
    @Volatile private var userSelected = false

    private val loaded: Deferred<Unit> = scope.async(io, start = CoroutineStart.LAZY) {
        val saved = try {
            AppLanguages.normalize(store.read())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null // unreadable storage: keep the default
        }
        if (saved != null && !userSelected) _language.value = saved
        val language = _language.value
        tolgee.showSaved(language)
        rebuild(language)
        // Tolgee's live values come in behind the first frame.
        scope.launch {
            tolgee.setLanguage(language)
        }
        scope.launch {
            tolgee.payload.collect { rebuild(_language.value) }
        }
    }

    /** Reads the saved language and the strings for it. Await before the first frame. */
    suspend fun ensureInitialized() = loaded.await()

    /** Switches the app language; unsupported tags are refused. */
    fun setLanguage(tag: String) {
        val language = requireNotNull(AppLanguages.normalize(tag)) { "Language $tag is not supported" }
        userSelected = true
        _language.value = language
        scope.launch {
            rebuild(language)
            runCatching { store.write(language) }.onFailure { Log.w(TAG, "Could not save the language: $it") }
            tolgee.setLanguage(language)
        }
    }

    /** On return to the foreground: Tolgee's throttled refresh. */
    fun onForeground() {
        if (!loaded.isCompleted) return
        scope.launch { tolgee.refresh() }
    }

    private suspend fun rebuild(language: String) {
        val chain = withContext(io) { bundled.chain(language) }
        if (_language.value != language) return // switched again meanwhile
        val payload = tolgee.payload.value?.takeIf { it.language == language }
        _strings.value = WbStrings(StringTable(language, chain, payload?.strings))
    }

    private companion object {
        const val TAG = "L10n"
    }
}
