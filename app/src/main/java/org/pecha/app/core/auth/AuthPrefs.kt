package org.pecha.app.core.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Who is using the app, as plain (not secret) markers. Same names as the
 * Flutter `shared_preferences` keys (`StorageKeys`), which the move-over
 * copies in. Calls touch disk on first use: make them off the main thread.
 */
interface AuthPrefs {
    /** The person chose to go on as a guest (with or without a guest account). */
    var isGuestMode: Boolean

    /** The guest has an account on the backend, whose tokens are the session. */
    var isGuestAccount: Boolean

    var currentUserId: String?

    /** Any marker by key: the sign-in method, `first_launch`, the legacy Auth0 ids. */
    fun string(key: String): String?

    fun putString(key: String, value: String?)

    fun boolean(key: String): Boolean?

    fun putBoolean(key: String, value: Boolean)

    /** Clears every identity marker on sign-out. Keeps `last_sign_in_method`, as Flutter does. */
    fun clearIdentity()

    /** Writes values the move-over found, by key. Strings, booleans and longs only. */
    fun putAll(values: Map<String, Any>)

    companion object {
        const val IS_GUEST_MODE = "is_guest_mode"
        const val IS_GUEST_ACCOUNT = "is_guest_account"
        const val CURRENT_USER_ID = "current_user_id"
        const val USER_DATA = "user_data"
        const val SIGN_IN_METHOD = "sign_in_method"
        const val LAST_SIGN_IN_METHOD = "last_sign_in_method"
        const val FIRST_LAUNCH = "first_launch"
        const val LEGACY_AUTH0_USER_ID = "legacy_auth0_user_id"
        const val LEGACY_AUTH0_BACKEND_USER_ID = "legacy_auth0_backend_user_id"
        const val LAST_SERVER_ENVIRONMENT = "last_server_environment"

        /** The Flutter keys the move-over copies, unchanged. */
        val FLUTTER_KEYS = listOf(
            IS_GUEST_MODE, IS_GUEST_ACCOUNT, CURRENT_USER_ID, USER_DATA, SIGN_IN_METHOD, LAST_SIGN_IN_METHOD,
            FIRST_LAUNCH, LEGACY_AUTH0_USER_ID, LEGACY_AUTH0_BACKEND_USER_ID, LAST_SERVER_ENVIRONMENT,
        )
    }
}

class SharedPrefsAuthPrefs(context: Context) : AuthPrefs {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("wb_auth", Context.MODE_PRIVATE)

    override var isGuestMode: Boolean
        get() = prefs.getBoolean(AuthPrefs.IS_GUEST_MODE, false)
        set(value) = edit { putBoolean(AuthPrefs.IS_GUEST_MODE, value) }

    override var isGuestAccount: Boolean
        get() = prefs.getBoolean(AuthPrefs.IS_GUEST_ACCOUNT, false)
        set(value) = edit { putBoolean(AuthPrefs.IS_GUEST_ACCOUNT, value) }

    override var currentUserId: String?
        get() = prefs.getString(AuthPrefs.CURRENT_USER_ID, null)
        set(value) = edit { if (value == null) remove(AuthPrefs.CURRENT_USER_ID) else putString(AuthPrefs.CURRENT_USER_ID, value) }

    override fun string(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String?) = edit { if (value == null) remove(key) else putString(key, value) }

    override fun boolean(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, false) else null

    override fun putBoolean(key: String, value: Boolean) = edit { putBoolean(key, value) }

    override fun clearIdentity() = edit {
        listOf(AuthPrefs.IS_GUEST_MODE, AuthPrefs.IS_GUEST_ACCOUNT, AuthPrefs.CURRENT_USER_ID, AuthPrefs.USER_DATA, AuthPrefs.SIGN_IN_METHOD)
            .forEach(::remove)
    }

    override fun putAll(values: Map<String, Any>) = edit {
        values.forEach { (k, v) ->
            when (v) {
                is String -> putString(k, v)
                is Boolean -> putBoolean(k, v)
                is Long -> putLong(k, v)
                is Int -> putLong(k, v.toLong())
            }
        }
    }

    /** commit, not apply: the guest flags must be on disk before the tokens are written. */
    private fun edit(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit(commit = true, action = block)
    }
}
