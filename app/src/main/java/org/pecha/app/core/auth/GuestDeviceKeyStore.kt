package org.pecha.app.core.auth

import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The random key that names this device's guest on the backend
 * (`POST /auth/guest`). Made once and kept: the same key brings back the same
 * guest. It is a credential for the guest, so it lives beside the session
 * tokens. Ported from Flutter `SecureGuestDeviceKeyStore`.
 */
interface GuestDeviceKeyStore {
    /** The stored key, made and stored first when there is none. */
    suspend fun readOrCreate(): String

    /** Replaces the key with a new one, for a key the backend refused. */
    suspend fun replace(): String

    /** Forgets the key once the guest has become an account. */
    suspend fun clear()
}

class SecureGuestDeviceKeyStore(
    private val values: SecureValues,
    private val random: Random = SecureRandom().asKotlinRandom(),
) : GuestDeviceKeyStore {
    private val lock = Mutex()
    private var cached: String? = null

    override suspend fun readOrCreate(): String = lock.withLock {
        cached?.let { return it }
        val stored = io { values.get(KEY) }
        if (stored != null && isValid(stored)) return stored.also { cached = it }
        newKey()
    }

    override suspend fun replace(): String = lock.withLock { newKey() }

    private suspend fun newKey(): String {
        val key = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })
        // Kept in memory only once stored: a guest made with a key that was
        // not saved could never be brought back after a restart.
        io { values.put(KEY, key) }
        cached = key
        return key
    }

    override suspend fun clear() = lock.withLock {
        cached = null
        io { values.remove(KEY) }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        const val KEY = "guest_device_key"

        /** The backend takes 32 to 128 of `A-Z a-z 0-9 _ -`. */
        const val LENGTH = 48
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-"
        private val VALID = Regex("^[A-Za-z0-9_-]{32,128}$")

        fun isValid(key: String) = VALID.matches(key)
    }
}
