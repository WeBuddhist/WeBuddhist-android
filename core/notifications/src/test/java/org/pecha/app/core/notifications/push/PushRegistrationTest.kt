package org.pecha.app.core.notifications.push

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.notifications.NotificationToggles
import org.pecha.app.core.notifications.PushDeviceStore

/** Ported from Flutter `push_notification_service_master_switch_test.dart`. */
@OptIn(ExperimentalCoroutinesApi::class)
class PushRegistrationTest {
    private class FakeMessaging : PushMessaging {
        var token: String? = "tok-1"
        var deleteTokenError: Exception? = null
        var deleteTokenCalls = 0

        /** When false, a delete leaves no token at all until one is minted later. */
        var mintsReplacement = true

        override suspend fun token() = token

        override suspend fun deleteToken() {
            deleteTokenCalls++
            deleteTokenError?.let {
                deleteTokenError = null
                throw it
            }
            token = if (mintsReplacement) "tok-${deleteTokenCalls + 1}" else null
        }
    }

    private class FakeRemote : PushDeviceRemote {
        var serverIdToReturn = "dev-1"
        var registerFailure: NetworkFailure? = null
        var unregisterFailure: NetworkFailure? = null
        val registered = mutableListOf<String>()
        val unregistered = mutableListOf<String>()
        val preferences = mutableListOf<Map<String, Boolean>>()

        /** The next call waits on it, so a test can change state while the request is in flight. */
        var holdRegister: CompletableDeferred<Unit>? = null
        var holdUnregister: CompletableDeferred<Unit>? = null

        override suspend fun register(token: String, deviceId: String, preferences: Map<String, Boolean>): Outcome<String?> {
            registered += token
            this.preferences += preferences
            holdRegister?.also { holdRegister = null }?.await()
            return registerFailure?.let { Outcome.Error(it) } ?: Outcome.Success(serverIdToReturn)
        }

        override suspend fun unregister(id: String): Outcome<Unit> {
            unregistered += id
            holdUnregister?.also { holdUnregister = null }?.await()
            return unregisterFailure?.let { Outcome.Error(it) } ?: Outcome.Success(Unit)
        }
    }

    private class FakeStore : PushDeviceStore {
        var fcmToken: String? = null
        var serverId: String? = null

        /** The next read of the server id waits on it. */
        var holdServerIdRead: CompletableDeferred<Unit>? = null

        override suspend fun fcmToken() = fcmToken

        override suspend fun setFcmToken(token: String?) {
            fcmToken = token
        }

        override suspend fun deviceId() = "device-1"

        override suspend fun serverId(): String? {
            holdServerIdRead?.also { holdServerIdRead = null }?.await()
            return serverId
        }

        override suspend fun setServerId(id: String?) {
            serverId = id
        }
    }

    private val messaging = FakeMessaging()
    private val remote = FakeRemote()
    private val store = FakeStore()
    private val shown = mutableListOf<PushMessage>()
    private var toggles = NotificationToggles()

    private fun TestScope.registration(signOutTimeout: Long = 4_000) = PushRegistration(
        messaging = messaging,
        remote = remote,
        store = store,
        toggles = { toggles },
        filter = ForegroundPushFilter(),
        display = { shown += it },
        scope = backgroundScope,
        initRetryBaseMillis = RETRY,
        reconcileRetryBaseMillis = RETRY,
        detachRetryBaseMillis = RETRY,
        signOutTimeoutMillis = signOutTimeout,
    )

    /** Waits long enough for the [attempt]th linear-backoff retry to have fired. */
    private fun TestScope.afterRetry(attempt: Int) {
        advanceTimeBy(RETRY * attempt + 5)
        runCurrent()
    }

    private suspend fun TestScope.signedIn(): PushRegistration = registration().apply {
        initialize()
        onAuthChanged(loggedIn = true)
        runCurrent()
        awaitReconciled()
    }

    // Master switch

    @Test
    fun `registration stores the backend device id and the plan and series gate`() = runTest {
        signedIn()
        assertEquals(listOf("tok-1"), remote.registered)
        assertEquals("dev-1", store.serverId)
        assertEquals("tok-1", store.fcmToken)
        assertEquals(listOf(mapOf("routine" to true)), remote.preferences)
    }

    @Test
    fun `the routine gate is master and routine together`() = runTest {
        toggles = NotificationToggles(routine = false)
        val push = signedIn()
        toggles = NotificationToggles(routine = true)
        push.refreshRegistration()
        runCurrent()
        assertEquals(listOf(mapOf("routine" to false), mapOf("routine" to true)), remote.preferences)
    }

    @Test
    fun `master off unregisters with the stored id and clears it`() = runTest {
        val push = signedIn()
        push.setMasterEnabled(false)
        runCurrent()
        assertEquals(listOf("dev-1"), remote.unregistered)
        assertNull(store.serverId)
    }

    @Test
    fun `master back on registers again`() = runTest {
        val push = signedIn()
        push.setMasterEnabled(false)
        runCurrent()
        remote.serverIdToReturn = "dev-2"
        push.setMasterEnabled(true)
        runCurrent()
        assertEquals(listOf("tok-1", "tok-1"), remote.registered)
        assertEquals("dev-2", store.serverId)
    }

    @Test
    fun `a token refresh while master is off does not re-register`() = runTest {
        val push = signedIn()
        push.setMasterEnabled(false)
        runCurrent()
        push.onToken("tok-2")
        runCurrent()
        assertEquals(listOf("tok-1"), remote.registered)
    }

    @Test
    fun `the same value twice is a no-op`() = runTest {
        val push = signedIn()
        push.setMasterEnabled(true)
        push.setMasterEnabled(true)
        runCurrent()
        assertEquals(listOf("tok-1"), remote.registered)
        assertEquals(emptyList<String>(), remote.unregistered)
    }

    @Test
    fun `signing in with master off removes a registration left from an earlier session`() = runTest {
        store.serverId = "dev-old"
        val push = registration()
        push.setMasterEnabled(false)
        push.initialize()
        push.onAuthChanged(loggedIn = true)
        runCurrent()
        assertEquals(emptyList<String>(), remote.registered)
        assertEquals(listOf("dev-old"), remote.unregistered)
        assertNull(store.serverId)
    }

    @Test
    fun `master off while signed out waits for sign-in`() = runTest {
        store.serverId = "dev-old"
        val push = registration()
        push.initialize()
        push.setMasterEnabled(false)
        runCurrent()
        assertEquals(emptyList<String>(), remote.unregistered)
        assertEquals("dev-old", store.serverId)
    }

    @Test
    fun `a failed unregister keeps the id for a later attempt`() = runTest {
        val push = signedIn()
        remote.unregisterFailure = NetworkFailure("offline")
        push.setMasterEnabled(false)
        runCurrent()
        assertEquals(listOf("dev-1"), remote.unregistered)
        assertEquals("dev-1", store.serverId)
    }

    // Master switch races

    @Test
    fun `master off while a register is in flight still unregisters`() = runTest {
        val push = registration()
        push.initialize()
        val hold = CompletableDeferred<Unit>().also { remote.holdRegister = it }
        push.onAuthChanged(loggedIn = true)
        runCurrent()
        assertEquals(listOf("tok-1"), remote.registered)
        assertNull(store.serverId)

        push.setMasterEnabled(false)
        runCurrent()
        assertEquals(emptyList<String>(), remote.unregistered)

        hold.complete(Unit)
        runCurrent()
        push.awaitReconciled()

        assertEquals(listOf("dev-1"), remote.unregistered)
        assertNull(store.serverId)
    }

    @Test
    fun `master back on while an unregister is in flight re-registers and keeps the new id`() = runTest {
        val push = signedIn()
        val hold = CompletableDeferred<Unit>().also { remote.holdUnregister = it }
        push.setMasterEnabled(false)
        runCurrent()
        assertEquals(listOf("dev-1"), remote.unregistered)

        remote.serverIdToReturn = "dev-2"
        push.setMasterEnabled(true)
        runCurrent()
        // The register waits for the unregister.
        assertEquals(listOf("tok-1"), remote.registered)

        hold.complete(Unit)
        runCurrent()
        push.awaitReconciled()

        assertEquals(listOf("tok-1", "tok-1"), remote.registered)
        assertEquals("dev-2", store.serverId)
    }

    /**
     * Flutter's unregister has already started here (Dart runs an async
     * function up to its first await at once); here both switches queue
     * before the loop runs, so it only sees "on". Either way it ends
     * registered, with the id kept.
     */
    @Test
    fun `off then on before either request lands ends registered once`() = runTest {
        val push = signedIn()
        push.setMasterEnabled(false)
        push.setMasterEnabled(true)
        runCurrent()
        push.awaitReconciled()

        assertEquals(emptyList<String>(), remote.unregistered)
        assertEquals(listOf("tok-1", "tok-1"), remote.registered)
        assertEquals("dev-1", store.serverId)
    }

    @Test
    fun `off then on while the unregister is in flight ends registered`() = runTest {
        val push = signedIn()
        val hold = CompletableDeferred<Unit>().also { remote.holdUnregister = it }
        push.setMasterEnabled(false)
        runCurrent()
        push.setMasterEnabled(true)
        runCurrent()
        hold.complete(Unit)
        runCurrent()
        push.awaitReconciled()

        assertEquals(listOf("dev-1"), remote.unregistered)
        assertEquals(listOf("tok-1", "tok-1"), remote.registered)
        assertEquals("dev-1", store.serverId)
    }

    // Reconcile retries

    @Test
    fun `a failed unregister is retried until it succeeds`() = runTest {
        val push = signedIn()
        remote.unregisterFailure = NetworkFailure("offline")
        push.setMasterEnabled(false)
        runCurrent()
        assertEquals("dev-1", store.serverId)

        remote.unregisterFailure = null
        afterRetry(1)

        assertEquals(listOf("dev-1", "dev-1"), remote.unregistered)
        assertNull(store.serverId)
    }

    @Test
    fun `a failed register is retried`() = runTest {
        remote.registerFailure = NetworkFailure("offline")
        val push = registration()
        push.initialize()
        push.onAuthChanged(loggedIn = true)
        runCurrent()
        assertEquals(listOf("tok-1"), remote.registered)

        remote.registerFailure = null
        afterRetry(1)

        assertEquals(listOf("tok-1", "tok-1"), remote.registered)
        assertEquals("dev-1", store.serverId)
    }

    @Test
    fun `an explicit request supersedes a pending retry`() = runTest {
        val push = signedIn()
        remote.unregisterFailure = NetworkFailure("offline")
        push.setMasterEnabled(false)
        runCurrent()

        // Changed their mind before the retry: only the register runs.
        push.setMasterEnabled(true)
        runCurrent()
        afterRetry(1)

        assertEquals(listOf("dev-1"), remote.unregistered)
        assertEquals(listOf("tok-1", "tok-1"), remote.registered)
        assertEquals("dev-1", store.serverId)
    }

    @Test
    fun `gives up after the retry cap and waits for the next event`() = runTest {
        val push = signedIn()
        remote.unregisterFailure = NetworkFailure("offline")
        push.setMasterEnabled(false)
        runCurrent()
        for (attempt in 1..PushRegistration.MAX_RECONCILE_RETRIES) afterRetry(attempt)
        val attempts = remote.unregistered.size
        assertEquals(PushRegistration.MAX_RECONCILE_RETRIES + 1, attempts)

        afterRetry(PushRegistration.MAX_RECONCILE_RETRIES + 1)
        assertEquals(attempts, remote.unregistered.size)

        remote.unregisterFailure = null
        push.refreshRegistration()
        runCurrent()
        assertEquals(attempts + 1, remote.unregistered.size)
        assertNull(store.serverId)
    }

    // Sign-out

    /** The order the sign-out hook and the session use: unregister first, then the signed-out snapshot. */
    private suspend fun TestScope.logOut(push: PushRegistration) {
        val unregister = launch { push.unregisterForSignOut() }
        push.onAuthChanged(loggedIn = false)
        unregister.join()
        runCurrent()
        push.awaitReconciled()
    }

    @Test
    fun `logout unregisters, deletes the token and clears the ids`() = runTest {
        val push = signedIn()
        logOut(push)
        assertEquals(listOf("dev-1"), remote.unregistered)
        assertEquals(1, messaging.deleteTokenCalls)
        assertNull(store.serverId)
        // The replacement token is kept for the next sign-in, not registered.
        assertEquals("tok-2", store.fcmToken)
        assertEquals(listOf("tok-1"), remote.registered)
    }

    @Test
    fun `a failed unregister still deletes the token`() = runTest {
        val push = signedIn()
        remote.unregisterFailure = NetworkFailure("offline")
        logOut(push)
        assertEquals(listOf("dev-1"), remote.unregistered)
        assertEquals(1, messaging.deleteTokenCalls)
        assertNull(store.serverId)
    }

    @Test
    fun `an expired session deletes the token without a backend call`() = runTest {
        val push = signedIn()
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        assertEquals(emptyList<String>(), remote.unregistered)
        assertEquals(1, messaging.deleteTokenCalls)
    }

    @Test
    fun `a failed token delete keeps the id for the next signed-out snapshot`() = runTest {
        val push = signedIn()
        messaging.deleteTokenError = IllegalStateException("offline")
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        assertEquals("dev-1", store.serverId)

        push.onAuthChanged(loggedIn = false)
        runCurrent()

        assertEquals(2, messaging.deleteTokenCalls)
        assertNull(store.serverId)
    }

    @Test
    fun `a failed token delete is retried without another auth event`() = runTest {
        val push = signedIn()
        messaging.deleteTokenError = IllegalStateException("offline")
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        assertEquals(1, messaging.deleteTokenCalls)
        assertEquals("dev-1", store.serverId)

        afterRetry(1)

        assertEquals(2, messaging.deleteTokenCalls)
        assertNull(store.serverId)
    }

    @Test
    fun `signing in cancels a pending detach retry`() = runTest {
        val push = signedIn()
        messaging.deleteTokenError = IllegalStateException("offline")
        push.onAuthChanged(loggedIn = false)
        runCurrent()

        push.onAuthChanged(loggedIn = true)
        runCurrent()
        afterRetry(1)

        assertEquals(1, messaging.deleteTokenCalls)
        assertEquals("dev-1", store.serverId)
    }

    @Test
    fun `a sign-in while the detach reads the stored id keeps the token`() = runTest {
        val push = signedIn()
        val read = CompletableDeferred<Unit>().also { store.holdServerIdRead = it }
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        push.onAuthChanged(loggedIn = true)
        read.complete(Unit)
        runCurrent()
        push.awaitReconciled()

        assertEquals(0, messaging.deleteTokenCalls)
        assertEquals("dev-1", store.serverId)
    }

    @Test
    fun `a guest install left registered by an old session is detached`() = runTest {
        store.serverId = "dev-old"
        val push = registration()
        push.initialize()
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        assertEquals(1, messaging.deleteTokenCalls)
        assertEquals(emptyList<String>(), remote.registered)
        assertNull(store.serverId)
    }

    @Test
    fun `a guest that never registered keeps its token`() = runTest {
        val push = registration()
        push.initialize()
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        assertEquals(0, messaging.deleteTokenCalls)
        assertEquals(emptyList<String>(), remote.registered)
    }

    @Test
    fun `one deadline bounds the whole sign-out unregister`() = runTest {
        val timeout = 100L
        val push = registration(signOutTimeout = timeout)
        store.serverId = "dev-old"
        // Both the running register and the unregister request stall.
        remote.holdRegister = CompletableDeferred()
        remote.holdUnregister = CompletableDeferred()
        push.initialize()
        push.onAuthChanged(loggedIn = true)
        runCurrent()

        val start = currentTime
        push.unregisterForSignOut()

        // A deadline per step would take at least twice the timeout.
        assertTrue(currentTime - start < timeout * 2)
    }

    @Test
    fun `a sign-out left with no token still registers the next sign-in`() = runTest {
        val push = signedIn()
        messaging.mintsReplacement = false
        logOut(push)
        assertEquals(1, messaging.deleteTokenCalls)
        assertNull(store.fcmToken)

        // The sign-in's first pass finds no token: a failure, not a silent no-op.
        remote.serverIdToReturn = "dev-2"
        push.onAuthChanged(loggedIn = true)
        runCurrent()
        assertEquals(listOf("tok-1"), remote.registered)

        // The backoff retry picks the token up once FCM mints one.
        messaging.token = "tok-late"
        afterRetry(1)

        assertEquals(listOf("tok-1", "tok-late"), remote.registered)
        assertEquals("tok-late", store.fcmToken)
        assertEquals("dev-2", store.serverId)
    }

    @Test
    fun `a sign-in while the sign-out unwinds is not dropped`() = runTest {
        val push = registration(signOutTimeout = 30)
        push.initialize()
        push.onAuthChanged(loggedIn = true)
        runCurrent()
        push.awaitReconciled()

        // Master off: its unregister stalls, still in flight for the rest of the test.
        val stalled = CompletableDeferred<Unit>().also { remote.holdUnregister = it }
        push.setMasterEnabled(false)
        runCurrent()

        // Sign out: the sign-out unregister gives up on the stalled pass after the timeout.
        val signOut = launch { push.unregisterForSignOut() }
        push.onAuthChanged(loggedIn = false)
        runCurrent()

        // Back in, master on, before any of that settles.
        remote.serverIdToReturn = "dev-2"
        push.setMasterEnabled(true)
        push.onAuthChanged(loggedIn = true)

        signOut.join()
        stalled.complete(Unit)
        runCurrent()
        push.awaitReconciled()

        // The request the sign-in queued survives the sign-out's wait.
        assertEquals(listOf("tok-1", "tok-1"), remote.registered)
        assertEquals("dev-2", store.serverId)
    }

    @Test
    fun `signing in again registers the fresh token`() = runTest {
        val push = signedIn()
        logOut(push)
        remote.serverIdToReturn = "dev-2"
        push.onAuthChanged(loggedIn = true)
        runCurrent()
        push.awaitReconciled()
        assertEquals(listOf("tok-1", "tok-2"), remote.registered)
        assertEquals("dev-2", store.serverId)
    }

    // Init

    @Test
    fun `a failed setup is retried`() = runTest {
        val failing = object : PushMessaging {
            var calls = 0

            override suspend fun token(): String? {
                calls++
                if (calls == 1) error("offline")
                return "tok-1"
            }

            override suspend fun deleteToken() = Unit
        }
        val push = PushRegistration(failing, remote, store, { toggles }, ForegroundPushFilter(), { shown += it }, backgroundScope, initRetryBaseMillis = RETRY)
        push.initialize()
        runCurrent()
        assertNull(store.fcmToken)

        afterRetry(1)

        assertEquals("tok-1", store.fcmToken)
    }

    // Foreground pushes: the last leg of "guests get no group chat notifications".

    private val chatPush = PushMessage(title = "New message", body = "Hello", data = mapOf("type" to "group_chat"))

    @Test
    fun `a guest sees nothing`() = runTest {
        val push = registration()
        push.initialize()
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        push.onForegroundMessage(chatPush)
        runCurrent()
        assertEquals(emptyList<PushMessage>(), shown)
    }

    @Test
    fun `a signed-in member sees it, unless a screen claims it or it has nothing to show`() = runTest {
        val filter = ForegroundPushFilter()
        val push = PushRegistration(messaging, remote, store, { toggles }, filter, { shown += it }, backgroundScope)
        push.onAuthChanged(loggedIn = true)
        runCurrent()

        push.onForegroundMessage(chatPush)
        push.onForegroundMessage(PushMessage(data = mapOf("type" to "silent")))
        runCurrent()
        assertEquals(listOf(chatPush), shown)

        filter.claim("chat screen") { it["type"] == "group_chat" }
        push.onForegroundMessage(chatPush)
        runCurrent()
        assertEquals(listOf(chatPush), shown)
    }

    @Test
    fun `one arriving before auth settles waits rather than being dropped`() = runTest {
        val push = registration()
        push.initialize()
        push.onForegroundMessage(chatPush)
        runCurrent()
        assertEquals(emptyList<PushMessage>(), shown)

        push.onAuthChanged(loggedIn = true)
        runCurrent()

        assertEquals(listOf(chatPush), shown)
    }

    @Test
    fun `one held from before a guest snapshot is then dropped`() = runTest {
        val push = registration()
        push.initialize()
        push.onForegroundMessage(chatPush)
        runCurrent()
        push.onAuthChanged(loggedIn = false)
        runCurrent()
        assertEquals(emptyList<PushMessage>(), shown)
    }

    private companion object {
        /** Short backoff unit; production uses seconds. */
        const val RETRY = 20L
    }
}
