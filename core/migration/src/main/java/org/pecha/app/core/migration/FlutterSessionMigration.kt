package org.pecha.app.core.migration

import androidx.core.content.edit
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.pecha.app.core.auth.AuthPrefs
import org.pecha.app.core.auth.SecureGuestDeviceKeyStore
import org.pecha.app.core.auth.SecureSessionTokenStore
import org.pecha.app.core.auth.SecureValues
import org.pecha.app.core.auth.SessionMigration
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.l10n.AppLanguageStore
import org.pecha.app.core.l10n.AppLanguages
import org.pecha.app.core.notifications.FlutterNotificationSettingsImport
import org.pecha.app.core.reader.FlutterReaderSettingsImport
import org.pecha.app.core.theme.ThemeModeStore

/** What the Flutter app left on the phone. */
interface FlutterLegacySource {
    /** A `flutter_secure_storage` value; null when none. Throws when one is stored but cannot be read. */
    fun secure(key: String): String?

    /** The `shared_preferences` values, without their `flutter.` prefix. */
    fun prefs(): Map<String, Any?>
}

class AndroidFlutterLegacySource(context: Context) : FlutterLegacySource {
    private val secure = FlutterSecureStorageReader(context)
    private val prefs = context.applicationContext.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)

    override fun secure(key: String): String? = secure.read(key)

    override fun prefs(): Map<String, Any?> =
        prefs.all.filterKeys { it.startsWith("flutter.") }.mapKeys { it.key.removePrefix("flutter.") }
}

/** Where the move-over keeps its progress. */
interface MigrationProgress {
    var done: Boolean
    var attempts: Int
    var prefsCopied: Boolean
}

class SharedPrefsMigrationProgress(context: Context) : MigrationProgress {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("wb_migration", Context.MODE_PRIVATE)

    override var done: Boolean
        get() = prefs.getBoolean("flutter_session_done", false)
        set(value) { prefs.edit(commit = true) { putBoolean("flutter_session_done", value) } }

    override var attempts: Int
        get() = prefs.getInt("flutter_session_attempts", 0)
        set(value) { prefs.edit(commit = true) { putInt("flutter_session_attempts", value) } }

    override var prefsCopied: Boolean
        get() = prefs.getBoolean("flutter_prefs_copied", false)
        set(value) { prefs.edit(commit = true) { putBoolean("flutter_prefs_copied", value) } }
}

/**
 * Moves what the Flutter app kept about who is signed in into the native
 * stores, on the first launch after the update and before anything reads the
 * session (CLAUDE.md: losing the session on update is a release blocker).
 *
 * - The session tokens, when they name this build's server
 *   (`ENVIRONMENT`), and the guest device key.
 * - The identity markers ([AuthPrefs.FLUTTER_KEYS]) unchanged, so
 *   `current_user_id` keeps the legacy Auth0 mapping and local data keyed by
 *   it is still found.
 * - `theme_mode`, and the UI language (`locale`).
 * - The reader's settings and their sync notes ([FlutterReaderSettingsImport]),
 *   so text size, fonts and layout picks survive the update.
 * - The notification toggles, the permission-asked flag and the push device
 *   id ([FlutterNotificationSettingsImport]); the push registration itself
 *   only when Flutter's `last_server_environment` is this build's server.
 *
 * A native value already there is never overwritten: the move can run again
 * after the person signed in natively. The Flutter files are left in place.
 * A secure value that cannot be read is no session, and is reported (its
 * exception class only); the read is tried again on the next
 * [MAX_ATTEMPTS] − 1 launches in case the keystore was only busy.
 */
class FlutterSessionMigration(
    private val source: FlutterLegacySource,
    private val values: SecureValues,
    private val server: String,
    private val authPrefs: AuthPrefs,
    private val theme: ThemeModeStore,
    private val language: AppLanguageStore,
    private val readerSettings: FlutterReaderSettingsImport,
    private val notificationSettings: FlutterNotificationSettingsImport,
    private val progress: MigrationProgress,
    private val nonFatals: NonFatals = NonFatals.Log,
) : SessionMigration {
    private val lock = Mutex()

    @Volatile private var finished = false

    override suspend fun runOnce() {
        if (finished) return
        lock.withLock {
            if (finished) return
            withContext(Dispatchers.IO) { run() }
            finished = true
        }
    }

    private suspend fun run() {
        if (progress.done) return
        if (!progress.prefsCopied) {
            copyPrefs()
            progress.prefsCopied = true
        }
        val secureOk = copySecure(SecureSessionTokenStore.KEY) { stored -> sessionFor(stored) } and
            copySecure(SecureGuestDeviceKeyStore.KEY) { stored -> stored.takeIf(SecureGuestDeviceKeyStore::isValid) }
        progress.attempts += 1
        if (secureOk || progress.attempts >= MAX_ATTEMPTS) {
            progress.done = true
            Log.i(TAG, "Flutter session move-over finished${if (secureOk) "" else " with unreadable values"}")
        }
    }

    private suspend fun copyPrefs() {
        val flutter = try {
            source.prefs()
        } catch (e: Exception) {
            nonFatals.record(e, "migration: read Flutter prefs")
            return
        }
        val identity = AuthPrefs.FLUTTER_KEYS.mapNotNull { key ->
            when (val v = flutter[key]) {
                is String, is Boolean, is Long -> key to v
                is Int -> key to v.toLong()
                else -> null
            }
        }.toMap()
        if (identity.isNotEmpty()) authPrefs.putAll(identity)
        val themeIndex = (flutter["theme_mode"] as? Number)?.toInt()
        if (themeIndex != null && themeIndex in 0..2 && theme.read() == null) theme.write(themeIndex)
        // Flutter keeps the UI language as a tag (`bo`, `zh-Hans`) under `locale`.
        val locale = AppLanguages.normalize(flutter["locale"] as? String)
        if (locale != null && language.read() == null) language.write(locale)
        try {
            readerSettings.importFlutter(flutter)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            nonFatals.record(e, "migration: copy Flutter reader settings")
        }
        try {
            notificationSettings.importFlutter(flutter, sameServer = flutter[LAST_SERVER_KEY] == server)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            nonFatals.record(e, "migration: copy Flutter notification settings")
        }
    }

    /** Copies one secure value through [convert] unless the native store already has one. False when it could not be read. */
    private fun copySecure(key: String, convert: (String) -> String?): Boolean {
        return try {
            if (values.get(key) != null) return true
            val stored = source.secure(key) ?: return true
            convert(stored)?.let { values.put(key, it) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            nonFatals.record(e, "migration: read Flutter $key")
            false
        }
    }

    /** The Flutter value as the native store writes it, or null when it is for another server or not a pair. */
    private fun sessionFor(stored: String): String? {
        val json = SecureSessionTokenStore.parse(stored)
        if (SecureSessionTokenStore.serverOf(json) != server) {
            Log.i(TAG, "The Flutter session is for another server; not moving it")
            return null
        }
        return stored.takeIf { SecureSessionTokenStore.tokensFrom(json) != null }
    }

    companion object {
        private const val TAG = "FlutterMigration"
        const val MAX_ATTEMPTS = 3

        /** The server the Flutter app last ran against (`ServerSwitchCleanupImpl.lastServerKey`). */
        const val LAST_SERVER_KEY = "last_server_environment"
    }
}
