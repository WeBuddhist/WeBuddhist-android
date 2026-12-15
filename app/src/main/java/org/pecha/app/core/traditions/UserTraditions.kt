package org.pecha.app.core.traditions

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.Outcome

/** Where the last codes and tags are kept between launches; keys are per account. */
interface TraditionsCache {
    suspend fun read(key: String): String?

    suspend fun save(key: String, value: String)
}

/** What [UserTraditions.sync] did: [saved] false when any add or remove failed; [traditions] is the list read back after. */
data class TraditionsSync(val saved: Boolean, val traditions: Outcome<List<UserTradition>>)

/**
 * The traditions the signed-in user follows, for every feature that narrows
 * content by them. Ported from Flutter `userTraditionCodesProvider`,
 * `traditionTagFilterProvider` and `UserTraditionsNotifier`
 * (WeBuddhist-app d3a07e671).
 *
 * - [codes]: sorted tradition codes (`pali`, `chinese`, `tibetan`).
 * - [tagFilter]: the library tags that narrow the chant list, empty for "do
 *   not filter" (see [resolveTraditionTagIds]).
 *
 * Both are null (loading) only while the session is not read yet or, on an
 * account's first lookup with nothing stored, while the lookup runs. Local
 * guests and signed-out users get empty lists and nothing is fetched; a guest
 * *account* is looked up like a signed-in one, as in Flutter. The stored
 * value of the account is the first value, and the server's replaces it if it
 * differs. A failed lookup keeps the stored value, or empty, never an error;
 * it is retried when the network comes back and from [retryIfFailed].
 *
 * Changing traditions goes through [sync], [add] and [remove], which look the
 * codes and tags up again afterwards ([refresh]).
 */
class UserTraditions(
    private val remote: TraditionsRemote,
    private val cache: TraditionsCache,
    private val session: StateFlow<SessionState>,
    private val backOnline: Flow<Unit>,
    private val scope: CoroutineScope,
) {
    private val _codes = MutableStateFlow<List<String>?>(null)
    val codes: StateFlow<List<String>?> = _codes.asStateFlow()

    private val _tagFilter = MutableStateFlow<List<String>?>(null)
    val tagFilter: StateFlow<List<String>?> = _tagFilter.asStateFlow()

    /** Bumped when the account changes or a lookup is restarted, so a late answer is dropped. */
    private var epoch = 0

    /** The account looked up, or null when there is none to look up. */
    private var account: String? = null
    private var lookup: Job? = null
    private var retry: Deferred<Unit>? = null
    private var codesFailed = false
    private var tagsFailed = false

    /** Follows the session and the network. Call once. */
    fun start() {
        scope.launch {
            session.collect { now ->
                val next = accountOf(now)
                when {
                    now is SessionState.Loading -> clear(loading = true)
                    next == null -> clear(loading = false)
                    next != account -> {
                        account = next
                        restart(firstForAccount = true)
                    }
                }
            }
        }
        scope.launch {
            backOnline.collect { retryIfFailed() }
        }
    }

    /** Looks the codes and tags up again, keeping the current ones until the answer comes. After the user's traditions change. */
    fun refresh() {
        if (account != null) restart(firstForAccount = false)
    }

    /**
     * Re-runs the lookup if the latest one failed, keeping the current values
     * until it succeeds. Returns once they are settled, so a caller can read
     * [codes] right after. Never throws.
     */
    suspend fun retryIfFailed() {
        // Let a lookup still in flight settle before deciding.
        lookup?.join()
        if (!codesFailed && !tagsFailed) return
        val mine = epoch
        val running = retry?.takeIf { it.isActive } ?: scope.async { resolve(mine) }.also { retry = it }
        running.await()
    }

    /** The user's traditions with names in [language], for the edit screens. */
    suspend fun list(language: String): Outcome<List<UserTradition>> = outcome("list user traditions") { remote.userTraditions(language) }

    /** Follows [code]. Best effort: false, and nothing saved, on failure. */
    suspend fun add(code: String): Boolean {
        val saved = attempt("save tradition $code") { remote.save(code) }
        if (saved) refresh()
        return saved
    }

    /** Stops following the tradition with [userTraditionId]. */
    suspend fun remove(userTraditionId: String): Boolean {
        val removed = attempt("delete tradition $userTraditionId") { remote.delete(userTraditionId) }
        if (removed) refresh()
        return removed
    }

    /**
     * Makes the user follow exactly [selectedCodes], given the [current] list:
     * removes the others first, then adds the new ones. Every request is tried
     * even after one fails. Whatever was saved, even in part, is what the
     * codes and tags then reflect. As Flutter's `syncSelections`.
     */
    suspend fun sync(current: List<UserTradition>, selectedCodes: Set<String>, language: String): TraditionsSync {
        val currentCodes = current.map { it.code }.toSet()
        val toRemove = current.filter { it.code !in selectedCodes }
        val toAdd = selectedCodes - currentCodes
        if (toRemove.isEmpty() && toAdd.isEmpty()) return TraditionsSync(saved = true, traditions = Outcome.Success(current))

        var saved = true
        for (tradition in toRemove) saved = attempt("delete tradition ${tradition.code}") { remote.delete(tradition.id) } && saved
        for (code in toAdd.sorted()) saved = attempt("save tradition $code") { remote.save(code) } && saved
        refresh()
        val after = list(language)
        return TraditionsSync(saved = saved && after is Outcome.Success, traditions = after)
    }

    /** The onboarding step's options in [language]. */
    suspend fun onboardingPaths(language: String): Outcome<List<TraditionPath>> = outcome("load tradition paths") { remote.onboardingPaths(language) }

    private fun clear(loading: Boolean) {
        epoch++
        account = null
        lookup?.cancel()
        lookup = null
        codesFailed = false
        tagsFailed = false
        val value = if (loading) null else emptyList<String>()
        _codes.value = value
        _tagFilter.value = value
    }

    private fun restart(firstForAccount: Boolean) {
        val mine = ++epoch
        lookup?.cancel()
        codesFailed = false
        tagsFailed = false
        if (firstForAccount) {
            _codes.value = null
            _tagFilter.value = null
        }
        lookup = scope.launch {
            if (firstForAccount) {
                val stored = readStored(codesKey(mine) ?: return@launch) to readStored(tagsKey(mine) ?: return@launch)
                if (mine != epoch) return@launch
                stored.first?.let { _codes.value = it }
                stored.second?.let { _tagFilter.value = it }
            }
            resolve(mine)
        }
    }

    /** One lookup of both values; drops the answer if [mine] is no longer current. Never throws. */
    private suspend fun resolve(mine: Int) = coroutineScope {
        val codesKey = codesKey(mine) ?: return@coroutineScope
        val tagsKey = tagsKey(mine) ?: return@coroutineScope
        val catalog = async { runCatchingLogged("fetch the tradition catalogue") { remote.catalog() } }
        // Codes don't depend on the language; names aren't used here.
        val selected = runCatchingLogged("fetch the user's traditions") { remote.userTraditions("en") }
        val codes = selected?.map { it.code }?.distinct()?.sorted()
        val tags = codes?.let { c -> catalog.await()?.let { resolveTraditionTagIds(it, c.toSet()) } }
        catalog.cancel()
        if (mine != epoch) return@coroutineScope

        codesFailed = codes == null
        tagsFailed = tags == null
        if (codes != null) {
            cache.trySave(codesKey, codes)
            if (codes != _codes.value) _codes.value = codes
        } else if (_codes.value == null) {
            _codes.value = emptyList()
        }
        if (tags != null) {
            cache.trySave(tagsKey, tags)
            if (tags != _tagFilter.value) _tagFilter.value = tags
        } else if (_tagFilter.value == null) {
            _tagFilter.value = emptyList()
        }
    }

    private fun codesKey(mine: Int) = account?.takeIf { mine == epoch }?.let { "tradition_codes:$it" }

    private fun tagsKey(mine: Int) = account?.takeIf { mine == epoch }?.let { "tradition_tags:$it" }

    private suspend fun readStored(key: String): List<String>? = try {
        cache.read(key)?.let { Json.decodeFromString<List<String>>(it) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Discarding unreadable stored $key: ${e.javaClass.simpleName}")
        null
    }

    private suspend fun TraditionsCache.trySave(key: String, value: List<String>) {
        try {
            save(key, Json.encodeToString(value))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not store $key: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun attempt(what: String, block: suspend () -> Unit): Boolean = runCatchingLogged(what) { block() } != null

    private suspend fun <T> outcome(what: String, block: suspend () -> T): Outcome<T> = try {
        Outcome.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not $what: ${e.javaClass.simpleName}")
        Outcome.Error(ExceptionMapper.map(e, context = what))
    }

    private suspend fun <T> runCatchingLogged(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not $what: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val TAG = "UserTraditions"

        /** The account whose traditions to look up, or null when there is none. Unknown ids share one key. */
        fun accountOf(state: SessionState): String? = when (state) {
            is SessionState.SignedIn -> state.userId ?: "unknown"
            is SessionState.GuestAccount -> state.userId ?: "unknown"
            else -> null
        }
    }
}
