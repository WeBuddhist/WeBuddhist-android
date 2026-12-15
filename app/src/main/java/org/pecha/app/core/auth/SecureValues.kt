package org.pecha.app.core.auth

import androidx.core.content.edit
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small secrets kept on the device: the session tokens and the guest device
 * key. Calls block on disk and the keystore, so make them off the main thread.
 */
interface SecureValues {
    /** null when nothing is stored. Throws when the store could not be read. */
    fun get(key: String): String?

    fun put(key: String, value: String)

    fun remove(key: String)
}

/**
 * [SecureValues] in a private SharedPreferences file, each value encrypted
 * with AES-GCM under a key that never leaves the Android Keystore.
 *
 * A value the key can no longer open (the key was lost, or the file came from
 * another install) is removed and reads as nothing: it can never be read
 * again, and keeping it would fail every later read the same way. Backups are
 * off for the app (`allowBackup="false"`), so that should stay rare.
 */
class KeystoreSecureValues(context: Context) : SecureValues {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    override fun get(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, existingKey() ?: throw Unreadable("no key"), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: Exception) {
            if (!e.isPermanent()) throw e
            Log.w(TAG, "Removing a value that can no longer be read (${e.javaClass.simpleName})")
            prefs.edit(commit = true) { remove(key) }
            null
        }
    }

    // commit, not apply: a write that failed must fail the call, not be lost later.
    @SuppressLint("ApplySharedPref", "UseKtx")
    @Synchronized
    override fun put(key: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: createKey())
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "Unexpected IV size ${iv.size}" }
        val sealed = iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        if (!prefs.edit().putString(key, Base64.encodeToString(sealed, Base64.NO_WRAP)).commit()) {
            throw java.io.IOException("Could not write $FILE")
        }
    }

    @SuppressLint("ApplySharedPref", "UseKtx")
    @Synchronized
    override fun remove(key: String) {
        if (!prefs.edit().remove(key).commit()) throw java.io.IOException("Could not write $FILE")
    }

    private fun existingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return keyStore.getKey(ALIAS, null) as SecretKey?
    }

    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private class Unreadable(message: String) : Exception(message)

    /** Failures that will happen again on every read of this value. */
    private fun Exception.isPermanent() = this is Unreadable || this is AEADBadTagException ||
        this is InvalidKeyException || this is UnrecoverableKeyException || this is IllegalArgumentException

    private companion object {
        const val TAG = "SecureValues"
        const val FILE = "wb_secure"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "wb_secure_values"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
