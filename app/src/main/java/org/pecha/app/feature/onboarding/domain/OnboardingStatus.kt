package org.pecha.app.feature.onboarding.domain

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.pecha.app.core.auth.SessionState

/** Whether the account has been through onboarding: [done] null while not known; [checking] while asking. */
data class Onboarding(val done: Boolean?, val checking: Boolean)

/**
 * The signed-in account's onboarding status, for the route guard. Ported
 * from the onboarding parts of Flutter `AuthNotifier`:
 *
 * - fetched as a full account signs in or is restored; a guest account
 *   skips onboarding, so it is not asked;
 * - a failed or slow fetch leaves it unknown (the guard fails open), and
 *   [refreshIfNeeded] retries on later navigations, at most every
 *   [retryDebounceMillis];
 * - an answer for a session that has since ended is dropped;
 * - [markCompleted] once the onboarding screens finish.
 */
class OnboardingStatus(
    private val fetch: suspend () -> Boolean,
    private val session: StateFlow<SessionState>,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val budgetMillis: Long = 10_000,
    private val retryDebounceMillis: Long = 5_000,
) {
    private val _state = MutableStateFlow(Onboarding(done = null, checking = false))
    val state: StateFlow<Onboarding> = _state.asStateFlow()

    /** Bumped when the account changes, so a late answer is dropped. */
    private var epoch = 0
    private var lastTry = Long.MIN_VALUE / 2

    /** Follows the session. Call once. */
    fun start() {
        scope.launch {
            var previous: SessionState? = null
            session.collect { now ->
                val wasAccount = previous is SessionState.SignedIn
                previous = now
                if (now is SessionState.SignedIn) {
                    if (!wasAccount) {
                        epoch++
                        _state.value = Onboarding(null, checking = false)
                        refresh(skipDebounce = true)
                    }
                } else if (wasAccount || _state.value.done != null) {
                    epoch++
                    _state.value = Onboarding(null, checking = false)
                }
            }
        }
    }

    /** On navigation: asks again when the status is still unknown. */
    fun refreshIfNeeded() {
        refresh(skipDebounce = false)
    }

    fun markCompleted() {
        _state.value = Onboarding(done = true, checking = false)
    }

    private fun refresh(skipDebounce: Boolean) {
        if (session.value !is SessionState.SignedIn) return
        val current = _state.value
        if (current.done != null || current.checking) return
        val now = clock()
        if (!skipDebounce && now - lastTry < retryDebounceMillis) return
        lastTry = now
        val mine = epoch
        _state.value = current.copy(checking = true)
        scope.launch {
            val done = try {
                withTimeoutOrNull(budgetMillis) { fetch() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not fetch the onboarding status: ${e.javaClass.simpleName}")
                null
            }
            if (mine != epoch) return@launch
            _state.value = Onboarding(done, checking = false)
        }
    }

    private companion object {
        const val TAG = "OnboardingStatus"
    }
}
