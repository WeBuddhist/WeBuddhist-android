package org.pecha.app.core.migration

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.AuthPrefs
import org.pecha.app.core.auth.FakeAuthPrefs
import org.pecha.app.core.auth.FakeSecureValues
import org.pecha.app.core.auth.SecureGuestDeviceKeyStore
import org.pecha.app.core.auth.SecureSessionTokenStore
import org.pecha.app.core.auth.SessionTokens
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.notifications.FlutterNotificationSettingsImport
import org.pecha.app.core.reader.FlutterReaderSettingsImport
import org.pecha.app.core.l10n.AppLanguageStore
import org.pecha.app.core.theme.ThemeModeStore

class FlutterSessionMigrationTest {
    private class FakeSource : FlutterLegacySource {
        val secure = mutableMapOf<String, String>()
        val prefs = mutableMapOf<String, Any?>()
        var secureError: Exception? = null

        override fun secure(key: String): String? {
            secureError?.let { throw it }
            return secure[key]
        }

        override fun prefs() = prefs
    }

    private class FakeTheme(var index: Int? = null) : ThemeModeStore {
        override suspend fun read() = index

        override suspend fun write(index: Int) {
            this.index = index
        }
    }

    private class FakeLanguage(var tag: String? = null) : AppLanguageStore {
        override suspend fun read() = tag

        override suspend fun write(tag: String) {
            this.tag = tag
        }
    }

    private class FakeProgress : MigrationProgress {
        override var done = false
        override var attempts = 0
        override var prefsCopied = false
    }

    private val source = FakeSource()
    private val values = FakeSecureValues()
    private val prefs = FakeAuthPrefs()
    private val theme = FakeTheme()
    private val language = FakeLanguage()
    private val progress = FakeProgress()
    private val reported = mutableListOf<String>()
    private val readerImports = mutableListOf<Map<String, Any?>>()
    private var readerImport = FlutterReaderSettingsImport { readerImports += it }
    private val notificationImports = mutableListOf<Pair<Map<String, Any?>, Boolean>>()
    private var notificationImport = FlutterNotificationSettingsImport { prefs, sameServer -> notificationImports += prefs to sameServer }

    private fun migration() = FlutterSessionMigration(source, values, "production", prefs, theme, language, readerImport, notificationImport, progress, NonFatals { _, where -> reported += where })

    private val session = """{"access_token":"a","refresh_token":"r","server":"production"}"""
    private val deviceKey = "d".repeat(48)

    @Test
    fun `the session, device key, identity and theme move over`() = runTest {
        source.secure[SecureSessionTokenStore.KEY] = session
        source.secure[SecureGuestDeviceKeyStore.KEY] = deviceKey
        source.prefs += mapOf("is_guest_mode" to true, "is_guest_account" to true, "current_user_id" to "auth0|x", "theme_mode" to 2L, "locale" to "zh-Hans", "unrelated" to "x")
        migration().runOnce()
        assertEquals(SessionTokens("a", "r"), SecureSessionTokenStore(values, "production").read())
        assertEquals(deviceKey, values.map[SecureGuestDeviceKeyStore.KEY])
        assertTrue(prefs.isGuestMode && prefs.isGuestAccount)
        assertEquals("auth0|x", prefs.currentUserId)
        assertFalse("unrelated" in prefs.stored)
        assertEquals(2, theme.index)
        assertEquals("zh-Hans", language.tag)
        assertTrue(progress.done)
    }

    @Test
    fun `a session for another server is left behind`() = runTest {
        source.secure[SecureSessionTokenStore.KEY] = session.replace("production", "development")
        migration().runOnce()
        assertNull(values.map[SecureSessionTokenStore.KEY])
        assertTrue(progress.done)
    }

    @Test
    fun `native values are never overwritten`() = runTest {
        values.map[SecureSessionTokenStore.KEY] = "native"
        theme.index = 1
        language.tag = "bo"
        source.secure[SecureSessionTokenStore.KEY] = session
        source.prefs["theme_mode"] = 2L
        source.prefs["locale"] = "en"
        migration().runOnce()
        assertEquals("native", values.map[SecureSessionTokenStore.KEY])
        assertEquals(1, theme.index)
        assertEquals("bo", language.tag)
    }

    @Test
    fun `a language this app does not offer is not moved`() = runTest {
        source.prefs["locale"] = "fr"
        migration().runOnce()
        assertNull(language.tag)
    }

    @Test
    fun `an invalid device key is not moved`() = runTest {
        source.secure[SecureGuestDeviceKeyStore.KEY] = "short"
        migration().runOnce()
        assertNull(values.map[SecureGuestDeviceKeyStore.KEY])
    }

    @Test
    fun `an unreadable value is reported, retried on later launches, then given up`() = runTest {
        source.secureError = IllegalStateException("keystore busy")
        repeat(FlutterSessionMigration.MAX_ATTEMPTS) { attempt ->
            assertFalse(progress.done)
            migration().runOnce()
            assertEquals(attempt + 1, progress.attempts)
        }
        assertTrue(progress.done)
        assertTrue(reported.all { it.startsWith("migration: read Flutter") } && reported.isNotEmpty())
        assertNull(values.map[SecureSessionTokenStore.KEY])
    }

    @Test
    fun `a retry that reads the session moves it, and the prefs are copied only once`() = runTest {
        source.secureError = IllegalStateException("busy")
        source.prefs["is_guest_mode"] = true
        migration().runOnce()
        prefs.isGuestMode = false // the person changed it natively meanwhile
        source.secureError = null
        source.secure[SecureSessionTokenStore.KEY] = session
        migration().runOnce()
        assertEquals(false, prefs.isGuestMode)
        assertEquals(session, values.map[SecureSessionTokenStore.KEY])
        assertTrue(progress.done)
    }

    @Test
    fun `once done it does nothing`() = runTest {
        progress.done = true
        source.secure[SecureSessionTokenStore.KEY] = session
        migration().runOnce()
        assertNull(values.map[SecureSessionTokenStore.KEY])
        assertFalse(AuthPrefs.IS_GUEST_MODE in prefs.stored)
    }

    @Test
    fun `the reader settings are handed over with the other prefs, once`() = runTest {
        source.prefs += mapOf("reader_original_step" to 5L, "reader_settings_owner" to "auth0|x")
        source.secure[SecureSessionTokenStore.KEY] = session

        migration().runOnce()
        migration().runOnce()

        assertEquals(listOf<Map<String, Any?>>(source.prefs), readerImports)
    }

    @Test
    fun `a reader settings copy that fails is reported and the session still moves`() = runTest {
        readerImport = FlutterReaderSettingsImport { error("disk full") }
        source.secure[SecureSessionTokenStore.KEY] = session
        source.prefs["theme_mode"] = 2L

        migration().runOnce()

        assertEquals(SessionTokens("a", "r"), SecureSessionTokenStore(values, "production").read())
        assertEquals(2, theme.index)
        assertEquals(listOf("migration: copy Flutter reader settings"), reported)
        assertTrue(progress.done)
    }

    @Test
    fun `the notification settings are handed over once, marked same server when Flutter last ran against this one`() = runTest {
        source.prefs += mapOf("notification_recitation_enabled" to false, "fcm_token" to "tok", "last_server_environment" to "production")

        migration().runOnce()
        migration().runOnce()

        assertEquals(listOf<Pair<Map<String, Any?>, Boolean>>(source.prefs to true), notificationImports)
    }

    @Test
    fun `a push registration made with another server, or with no server recorded, is not this server's`() = runTest {
        source.prefs["last_server_environment"] = "development"
        migration().runOnce()
        assertEquals(false, notificationImports.single().second)

        notificationImports.clear()
        source.prefs.remove("last_server_environment")
        FlutterSessionMigration(source, values, "production", prefs, theme, language, readerImport, notificationImport, FakeProgress(), NonFatals { _, _ -> }).runOnce()
        assertEquals(false, notificationImports.single().second)
    }

    @Test
    fun `a notification settings copy that fails is reported and the session still moves`() = runTest {
        notificationImport = FlutterNotificationSettingsImport { _, _ -> error("disk full") }
        source.secure[SecureSessionTokenStore.KEY] = session

        migration().runOnce()

        assertEquals(SessionTokens("a", "r"), SecureSessionTokenStore(values, "production").read())
        assertEquals(listOf("migration: copy Flutter notification settings"), reported)
        assertTrue(progress.done)
    }
}
