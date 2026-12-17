package org.pecha.app.core.notifications

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The defaults and keys of Flutter `NotificationNotifier` (`_loadBool`,
 * `defaultValue: true`), `notification_permission_prompt.dart` and the push
 * service's `StorageKeys`.
 */
class NotificationSettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()
    private var file: File? = null
    private var made = 0

    /** A store over a fresh file; [reopen] reads the last file again, as after a restart. */
    private fun store(reopen: Boolean = false): NotificationSettingsStore {
        if (reopen && file != null) {
            val last = scopes.removeAt(scopes.lastIndex)
            last.cancel()
            runBlocking { last.coroutineContext.job.join() }
        } else {
            file = File(folder.newFolder(), "${NotificationSettingsStore.NAME}.preferences_pb")
        }
        val target = file!!
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        return NotificationSettingsStore(PreferenceDataStoreFactory.create(scope = scope) { target }) { "device-${++made}" }
    }

    @After fun stop() = scopes.forEach { it.cancel() }

    @Test fun `every toggle is on until switched off`() = runTest {
        assertEquals(NotificationToggles(), store().toggles.first())
        assertTrue(NotificationToggles().run { master && routine && recitation && practice && timer })
    }

    @Test fun `a toggle switched off stays off after a restart and leaves the others on`() = runTest {
        store().setToggles { it.copy(recitation = false) }

        val reread = store(reopen = true).toggles.first()
        assertFalse(reread.recitation)
        assertEquals(NotificationToggles(recitation = false), reread)
    }

    @Test fun `the permission ask is remembered`() = runTest {
        val store = store()
        assertFalse(store.permissionAsked())
        store.markPermissionAsked()
        assertTrue(store(reopen = true).permissionAsked())
    }

    @Test fun `the device id is made once and kept`() = runTest {
        val store = store()
        val first = store.deviceId()
        assertEquals(first, store.deviceId())
        assertEquals(first, store(reopen = true).deviceId())
    }

    @Test fun `two callers at once get the same device id`() = runTest {
        val store = store()
        val ids = (1..8).map { async(Dispatchers.IO) { store.deviceId() } }.awaitAll()
        assertEquals(1, ids.toSet().size)
    }

    @Test fun `token and server id are kept and cleared`() = runTest {
        val store = store()
        store.setFcmToken("tok")
        store.setServerId("srv")
        val reread = store(reopen = true)
        assertEquals("tok", reread.fcmToken())
        assertEquals("srv", reread.serverId())

        reread.setFcmToken(null)
        reread.setServerId(null)
        assertNull(reread.fcmToken())
        assertNull(reread.serverId())
    }

    @Test fun `keys are the Flutter StorageKeys names, so the copy from Flutter is one to one`() {
        val c = NotificationSettingsStore
        assertEquals(
            listOf(
                "notification_master_enabled", "notification_routine_enabled", "notification_recitation_enabled",
                "notification_practice_enabled", "notification_timer_enabled", "notification_permission_asked",
                "fcm_token", "push_device_id", "push_device_server_id",
            ),
            listOf(c.MASTER, c.ROUTINE, c.RECITATION, c.PRACTICE, c.TIMER, c.PERMISSION_ASKED, c.FCM_TOKEN, c.PUSH_DEVICE_ID, c.PUSH_DEVICE_SERVER_ID).map { it.name },
        )
    }

    // ---- the copy from Flutter's shared_preferences ----

    private val flutter = mapOf<String, Any?>(
        "notification_master_enabled" to true,
        "notification_routine_enabled" to false,
        "notification_timer_enabled" to false,
        "notification_permission_asked" to true,
        "push_device_id" to "flutter-device",
        "fcm_token" to "flutter-token",
        "push_device_server_id" to "srv-1",
        "unrelated" to "x",
    )

    @Test fun `the toggles, the permission ask and the device id come over`() = runTest {
        val store = store()
        store.importFlutter(flutter, sameServer = false)

        assertEquals(NotificationToggles(routine = false, timer = false), store.toggles.first())
        assertTrue(store.permissionAsked())
        assertEquals("flutter-device", store.deviceId())
    }

    @Test fun `the push registration comes over only from the same server`() = runTest {
        val other = store()
        other.importFlutter(flutter, sameServer = false)
        assertNull(other.fcmToken())
        assertNull(other.serverId())

        val same = store()
        same.importFlutter(flutter, sameServer = true)
        assertEquals("flutter-token", same.fcmToken())
        assertEquals("srv-1", same.serverId())
    }

    @Test fun `a value already set natively is kept`() = runTest {
        val store = store()
        store.setToggles { it.copy(routine = true, recitation = false) }
        val native = store.deviceId()

        store.importFlutter(flutter + ("notification_recitation_enabled" to true), sameServer = true)

        val toggles = store.toggles.first()
        assertTrue(toggles.routine)
        assertFalse(toggles.recitation)
        assertEquals(native, store.deviceId())
    }

    @Test fun `values of the wrong type or empty are skipped`() = runTest {
        val store = store()
        store.importFlutter(mapOf("notification_master_enabled" to "false", "push_device_id" to "", "fcm_token" to 3L), sameServer = true)

        assertTrue(store.toggles.first().master)
        assertEquals("device-1", store.deviceId())
        assertNull(store.fcmToken())
    }
}
