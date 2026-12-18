package org.pecha.app.core.notifications.push

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.notifications.NotificationToggles
import org.pecha.app.core.notifications.PushDeviceStore

/** What the bootstrap feeds in (Flutter `pushNotificationBootstrapProvider`). */
class PushBootstrapTest {
    private val registered = mutableListOf<Map<String, Boolean>>()
    private val unregistered = mutableListOf<String>()
    private var serverId: String? = null

    private val remote = object : PushDeviceRemote {
        override suspend fun register(token: String, deviceId: String, preferences: Map<String, Boolean>): Outcome<String?> {
            registered += preferences
            return Outcome.Success("dev-1").also { serverId = "dev-1" }
        }

        override suspend fun unregister(id: String): Outcome<Unit> {
            unregistered += id
            return Outcome.Success(Unit)
        }
    }

    private val store = object : PushDeviceStore {
        override suspend fun fcmToken(): String? = null
        override suspend fun setFcmToken(token: String?) = Unit
        override suspend fun deviceId() = "device-1"
        override suspend fun serverId() = serverId
        override suspend fun setServerId(id: String?) {
            serverId = id
        }
    }

    private val messaging = object : PushMessaging {
        override suspend fun token() = "tok-1"
        override suspend fun deleteToken() = Unit
    }

    @Test
    fun `a full account registers, a guest does not, and toggles reach the registration`() = runTest {
        val session = MutableStateFlow<SessionState>(SessionState.Loading)
        val toggles = MutableStateFlow(NotificationToggles())
        val push = PushRegistration(messaging, remote, store, { toggles.value }, ForegroundPushFilter(), {}, backgroundScope)
        PushBootstrap(push, session, toggles, backgroundScope).start()
        runCurrent()
        assertEquals(emptyList<Any>(), registered)

        session.value = SessionState.GuestAccount("g1")
        runCurrent()
        assertEquals(emptyList<Any>(), registered)

        session.value = SessionState.SignedIn("u1")
        runCurrent()
        assertEquals(listOf(mapOf("routine" to true)), registered)

        // Routine sends the registration again with the new gate.
        toggles.value = NotificationToggles(routine = false)
        runCurrent()
        assertEquals(mapOf("routine" to false), registered.last())

        // A local-only toggle changes nothing on the backend.
        toggles.value = toggles.value.copy(timer = false)
        runCurrent()
        assertEquals(2, registered.size)

        // Master off unregisters.
        toggles.value = toggles.value.copy(master = false)
        runCurrent()
        assertEquals(listOf("dev-1"), unregistered)
    }
}
