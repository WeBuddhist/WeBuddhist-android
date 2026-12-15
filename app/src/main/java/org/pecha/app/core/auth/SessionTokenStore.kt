package org.pecha.app.core.auth

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The backend's own tokens: the app session since sign-in moved to Firebase. */
data class SessionTokens(
    /** API bearer. A JWT whose `sub` is the backend user id. */
    val accessToken: String,
    /** Sent to `POST /auth/refresh-token` for a new [accessToken]. */
    val refreshToken: String,
) {
    fun withAccessToken(accessToken: String) = copy(accessToken = accessToken)

    override fun toString() = "SessionTokens(…)"
}

/** Where the session tokens are kept on the device. */
interface SessionTokenStore {
    /**
     * null when nothing is stored. Throws when the store could not be read,
     * which says nothing about whether a session exists.
     */
    suspend fun read(): SessionTokens?

    suspend fun write(tokens: SessionTokens)

    suspend fun clear()
}

/**
 * [SecureValues] with the tokens held in memory after the first read, so
 * requests do not hit the keystore each time. Ported from Flutter
 * `SecureSessionTokenStore`.
 *
 * The pair is kept as **one** value, `{access_token, refresh_token, server}`,
 * so a failed write can never leave one account's access token beside
 * another's refresh token.
 *
 * The value names the server that issued it ([server], the build's
 * `ENVIRONMENT`). Tokens sent to another server are refused with a 500 the
 * app cannot tell from an outage, so a session from another server, or one
 * saved before sessions named their server, reads as none and is removed.
 */
class SecureSessionTokenStore(
    private val values: SecureValues,
    val server: String,
) : SessionTokenStore {
    private val lock = Mutex()
    private var cached: SessionTokens? = null
    private var loaded = false

    override suspend fun read(): SessionTokens? = lock.withLock {
        if (loaded) return cached
        val stored = parse(io { values.get(KEY) })
        cached = if (stored != null && stored.string(SERVER) != server) {
            removeForeign(stored.string(SERVER))
            null
        } else {
            tokensFrom(stored)
        }
        loaded = true
        cached
    }

    /** Best effort: if the delete fails, the session still reads as none here, and the next launch removes it. */
    private suspend fun removeForeign(storedServer: String?) {
        Log.i(TAG, "Removing a session saved for ${storedServer?.let { "the \"$it\" server" } ?: "an unnamed server"}; this build uses \"$server\"")
        runCatching { io { values.remove(KEY) } }.onFailure { Log.w(TAG, "Could not remove the other server's session: $it") }
    }

    override suspend fun write(tokens: SessionTokens) = lock.withLock {
        // Memory first: the session is usable even if the keystore write
        // fails, and then only the next launch asks for a sign-in.
        cached = tokens
        loaded = true
        val value = buildJsonObject {
            put(ACCESS, tokens.accessToken)
            put(REFRESH, tokens.refreshToken)
            put(SERVER, server)
        }
        io { values.put(KEY, value.toString()) }
    }

    override suspend fun clear() = lock.withLock {
        cached = null
        loaded = true
        io { values.remove(KEY) }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        const val KEY = "session_tokens"
        private const val TAG = "SessionTokenStore"
        private const val ACCESS = "access_token"
        private const val REFRESH = "refresh_token"
        private const val SERVER = "server"

        /** The stored value as an object, or null when nothing (readable) is stored. */
        internal fun parse(stored: String?): JsonObject? {
            if (stored.isNullOrEmpty()) return null
            return runCatching { Json.parseToJsonElement(stored).jsonObject }.getOrNull()
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        /** null for nothing stored, or a value that is not a complete pair. */
        internal fun tokensFrom(json: JsonObject?): SessionTokens? {
            val access = json?.string(ACCESS)
            val refresh = json?.string(REFRESH)
            if (access.isNullOrEmpty() || refresh.isNullOrEmpty()) return null
            return SessionTokens(access, refresh)
        }

        /** The server a stored value names, for the Flutter move-over. */
        internal fun serverOf(json: JsonObject?): String? = json?.string(SERVER)
    }
}
