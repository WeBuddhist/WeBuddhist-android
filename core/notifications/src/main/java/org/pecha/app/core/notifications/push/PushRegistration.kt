package org.pecha.app.core.notifications.push

import android.util.Log
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.notifications.NotificationToggles
import org.pecha.app.core.notifications.PushDeviceStore

/**
 * Keeps this install's backend push registration in line with the token,
 * the session and the master switch, and shows pushes that come while the
 * app is open. Ported from Flutter `PushNotificationService`.
 *
 * - Registers the token once a full account signs in (guests count as
 *   signed out), and again when FCM rotates it.
 * - Master OFF unregisters the device, so no server push of any kind
 *   reaches it: the OS shows background pushes before the app can filter
 *   them. ON registers it again.
 * - Signing out unregisters while the token still works
 *   ([unregisterForSignOut]); any signed-out state then deletes the FCM
 *   token, so a backend record left behind can no longer deliver.
 * - Register and unregister run one at a time through one loop that reads
 *   the wanted state again after every pass; a failed pass is retried with
 *   linear backoff.
 *
 * [scope] must run one coroutine at a time (a single-threaded dispatcher):
 * every entry point hops onto it, so the state below needs no locks, as in
 * Dart's event loop.
 */
class PushRegistration(
    private val messaging: PushMessaging,
    private val remote: PushDeviceRemote,
    private val store: PushDeviceStore,
    private val toggles: suspend () -> NotificationToggles,
    private val filter: ForegroundPushFilter,
    private val display: ForegroundPushDisplay,
    private val scope: CoroutineScope,
    private val initRetryBaseMillis: Long = 5_000,
    private val reconcileRetryBaseMillis: Long = 5_000,
    private val detachRetryBaseMillis: Long = 5_000,
    private val signOutTimeoutMillis: Long = 4_000,
) {
    private val serial = scope.coroutineContext[ContinuationInterceptor] ?: error("PushRegistration needs a dispatcher")

    private var token: String? = null
    private var loggedIn = false

    /** False until the first settled session. Until then foreground pushes wait in [pendingForeground]. */
    private var authKnown = false
    private val pendingForeground = mutableListOf<PushMessage>()

    /** The master switch. While false the device is kept unregistered. */
    private var masterEnabled = true

    private var initialized = false
    private var initializing = false
    private var initRetryCount = 0
    private var initRetryJob: Job? = null

    private var reconciling: Job? = null
    private var reconcileRequested = false
    private var reconcileRetryJob: Job? = null
    private var reconcileRetryCount = 0

    private var signOutUnregister: Deferred<Unit>? = null
    private var detaching: Job? = null
    private var detachRetryJob: Job? = null
    private var detachRetryCount = 0

    /**
     * One-time setup: reads the token and registers it. Calls after a
     * success are ignored; a failure schedules a backoff retry
     * ([MAX_INIT_RETRIES]) and leaves the next call free to try again.
     */
    fun initialize() {
        scope.launch {
            if (initialized || initializing) return@launch
            initializing = true
            try {
                messaging.token()?.let { onTokenNow(it) }
                initialized = true
                initRetryCount = 0
                initRetryJob?.cancel()
                initRetryJob = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("Push initialization failed: ${e.javaClass.simpleName}")
                scheduleInitRetry()
            } finally {
                initializing = false
            }
        }
    }

    private fun scheduleInitRetry() {
        if (initialized || initRetryCount >= MAX_INIT_RETRIES) return
        initRetryCount++
        val wait = initRetryBaseMillis * initRetryCount
        initRetryJob?.cancel()
        initRetryJob = scope.launch {
            delay(wait)
            initRetryJob = null
            if (!initialized) initialize()
        }
    }

    /** FCM rotated the token (`FirebaseMessagingService.onNewToken`). */
    fun onToken(token: String) {
        scope.launch { onTokenNow(token) }
    }

    private suspend fun onTokenNow(token: String) {
        if (token == this.token) return
        this.token = token
        store.setFcmToken(token)
        // Debug only: copy it into the Firebase console to send a test push.
        if (DEBUG_TOKEN) log("FCM token: $token")
        requestReconcile()
        awaitReconciled()
    }

    /**
     * The latest settled session: [loggedIn] for a full account, false for
     * signed out and guests. Signing in registers; any signed-out state
     * detaches the install from the account it was registered under.
     */
    fun onAuthChanged(loggedIn: Boolean) {
        scope.launch {
            val signedIn = loggedIn && !this@PushRegistration.loggedIn
            this@PushRegistration.loggedIn = loggedIn
            if (!authKnown) {
                authKnown = true
                flushPendingForeground()
            }
            if (signedIn) requestReconcile()
            // A fresh snapshot supersedes a pending detach retry.
            detachRetryJob?.cancel()
            detachRetryJob = null
            detachRetryCount = 0
            if (!loggedIn) startDetach()
        }
    }

    /** The master switch. OFF unregisters the device so every server push stops; ON registers it again. */
    fun setMasterEnabled(enabled: Boolean) {
        scope.launch {
            if (masterEnabled == enabled) return@launch
            masterEnabled = enabled
            requestReconcile()
        }
    }

    /** Sends the registration again with the latest toggles (the routine toggle changed). */
    fun refreshRegistration() {
        scope.launch { requestReconcile() }
    }

    /** Waits until the backend registration matches the current state. Never throws. */
    suspend fun awaitReconciled() {
        withContext(serial) { reconciling }?.join()
    }

    /**
     * Removes this device's registration for the account signing out. Call it
     * before the session ends: the endpoint needs that account's token. Best
     * effort: never throws, and gives up after [signOutTimeoutMillis] for the
     * whole sequence.
     */
    suspend fun unregisterForSignOut() {
        val running = withContext(serial) {
            signOutUnregister ?: scope.async {
                try {
                    withTimeout(signOutTimeoutMillis) { unregisterStoredDevice() }
                } catch (e: TimeoutCancellationException) {
                    log("Sign-out unregister timed out")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Sign-out unregister failed: ${e.javaClass.simpleName}")
                } finally {
                    signOutUnregister = null
                }
            }.also { signOutUnregister = it }
        }
        running.await()
    }

    private suspend fun unregisterStoredDevice() {
        quiesceReconcile()
        val id = store.serverId()?.ifEmpty { null } ?: return
        when (val result = remote.unregister(id)) {
            is Outcome.Error -> log("Sign-out unregister failed: ${result.failure.message}")
            is Outcome.Success -> log("Device unregistered for sign-out")
        }
    }

    private fun startDetach() {
        if (detaching != null) return
        detaching = scope.launch {
            try {
                detachFromAccount()
            } finally {
                detaching = null
            }
        }
    }

    /**
     * Stops the last account's pushes reaching this install once nobody is
     * signed in: deleting the FCM token needs no session, and a backend
     * record left behind then delivers nothing. Runs only while a
     * registration id is stored. On failure the id is kept and a backoff
     * retry is scheduled.
     */
    private suspend fun detachFromAccount() {
        try {
            signOutUnregister?.await()
            quiesceReconcile()
            // Signed back in meanwhile: the registration is theirs now.
            if (loggedIn) return
            store.serverId()?.ifEmpty { null } ?: return
            // Again after the read: a sign-in landing meanwhile registered this token.
            if (loggedIn) return

            messaging.deleteToken()
            detachRetryCount = 0
            store.setServerId(null)
            store.setFcmToken(null)
            token = null
            log("Push token deleted after sign-out")

            // Mint the replacement now, so the next sign-in has one to register.
            messaging.token()?.let { onTokenNow(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Push detach after sign-out failed: ${e.javaClass.simpleName}")
            scheduleDetachRetry()
        }
    }

    private fun scheduleDetachRetry() {
        if (loggedIn || detachRetryCount >= MAX_DETACH_RETRIES) return
        detachRetryCount++
        val wait = detachRetryBaseMillis * detachRetryCount
        detachRetryJob?.cancel()
        detachRetryJob = scope.launch {
            delay(wait)
            detachRetryJob = null
            if (!loggedIn) startDetach()
        }
    }

    /**
     * Waits, within [signOutTimeoutMillis], for a pass already running, so a
     * sign-out never races a register. Queued work is left alone: a pass
     * while signed out does nothing, and dropping it would lose a request
     * from a session that signed back in meanwhile.
     */
    private suspend fun quiesceReconcile() {
        val running = reconciling ?: return
        withTimeoutOrNull(signOutTimeoutMillis) { running.join() }
    }

    /**
     * Brings the backend registration in line with the token, session and
     * master switch. One loop, reading the wanted state again after every
     * pass, so master OFF during a register still unregisters, and ON during
     * an unregister keeps the new id.
     */
    private fun requestReconcile() {
        // An explicit request supersedes a pending retry.
        reconcileRetryJob?.cancel()
        reconcileRetryJob = null
        reconcileRequested = true
        if (reconciling == null) reconciling = scope.launch { runReconcile() }
    }

    private suspend fun runReconcile() {
        var succeeded = true
        try {
            while (reconcileRequested) {
                reconcileRequested = false
                succeeded = if (masterEnabled) register() else unregister()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            succeeded = false
            log("Push registration reconcile failed: ${e.javaClass.simpleName}")
        } finally {
            reconciling = null
            when {
                // A request that came while the loop was ending starts a new one.
                reconcileRequested -> requestReconcile()
                succeeded -> reconcileRetryCount = 0
                else -> scheduleReconcileRetry()
            }
        }
    }

    private fun scheduleReconcileRetry() {
        if (reconcileRetryCount >= MAX_RECONCILE_RETRIES) {
            log("Push registration still out of sync after $MAX_RECONCILE_RETRIES retries; waiting for the next event")
            return
        }
        reconcileRetryCount++
        val wait = reconcileRetryBaseMillis * reconcileRetryCount
        reconcileRetryJob?.cancel()
        reconcileRetryJob = scope.launch {
            delay(wait)
            reconcileRetryJob = null
            reconcileRequested = true
            if (reconciling == null) reconciling = scope.launch { runReconcile() }
        }
    }

    /** False when the backend call failed and a retry is worthwhile. */
    private suspend fun register(): Boolean {
        if (!loggedIn) return true
        val current = token ?: run {
            // Signed in with no token is a failure, not a no-op: minting after the
            // sign-out delete can come back empty, and the backoff tries again.
            val minted = messaging.token() ?: run {
                log("No FCM token yet; registration will be retried")
                return false
            }
            token = minted
            store.setFcmToken(minted)
            minted
        }
        val result = remote.register(current, store.deviceId(), preferences())
        return when (result) {
            is Outcome.Error -> {
                log("Token registration failed: ${result.failure.message}")
                false
            }
            is Outcome.Success -> {
                result.value?.let { store.setServerId(it) }
                log("Token registered")
                true
            }
        }
    }

    /**
     * Removes the registration kept from the last register. Nothing to do
     * when there is none, or while signed out (the endpoint needs the
     * session). The id is kept on failure.
     */
    private suspend fun unregister(): Boolean {
        val id = store.serverId()?.ifEmpty { null } ?: return true
        if (!loggedIn) return true
        return when (val result = remote.unregister(id)) {
            is Outcome.Error -> {
                log("Device unregister failed: ${result.failure.message}")
                false
            }
            is Outcome.Success -> {
                // Only forget the id this call removed.
                if (store.serverId() == id) store.setServerId(null)
                log("Device unregistered")
                true
            }
        }
    }

    /**
     * The one push preference the backend gates on: plan and series pushes,
     * on while both master and routine are. Recitation, mala and timer are
     * local only.
     */
    private suspend fun preferences(): Map<String, Boolean> {
        val t = toggles()
        return mapOf("routine" to (t.master && t.routine))
    }

    /** A push that came while the app is open (`FirebaseMessagingService.onMessageReceived` in the foreground). */
    fun onForegroundMessage(message: PushMessage) {
        scope.launch { showNow(message) }
    }

    private fun showNow(message: PushMessage) {
        if (!message.hasNotification) return
        // The session is still being restored; judged once it settles.
        if (!authKnown) {
            pendingForeground += message
            return
        }
        // Pushes only target signed-in accounts: one now is left over from the last session.
        if (!loggedIn) {
            log("Foreground push suppressed: signed out")
            return
        }
        if (!filter.shouldShow(message.data)) {
            log("Foreground push suppressed: already on screen")
            return
        }
        display.show(message)
    }

    private fun flushPendingForeground() {
        val pending = pendingForeground.toList()
        pendingForeground.clear()
        pending.forEach(::showNow)
    }

    private fun log(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    companion object {
        private const val TAG = "PushRegistration"

        /** Logs the full token; flip on locally to send a test push from the Firebase console. */
        private const val DEBUG_TOKEN = false

        /** Automatic retries after a failed setup. */
        const val MAX_INIT_RETRIES = 3

        /** Automatic retries after a failed register or unregister; beyond this the next event tries again. */
        const val MAX_RECONCILE_RETRIES = 5

        /** Automatic retries after a failed token delete; beyond this the next signed-out snapshot tries again. */
        const val MAX_DETACH_RETRIES = 3
    }
}
