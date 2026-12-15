/*
 * Read-only port of the Android cipher code of flutter_secure_storage 10.3.1
 * (com.it_nomads.fluttersecurestorage: StorageCipherFactory,
 * KeyCipherImplementationRSA18, KeyCipherImplementationRSAOAEP,
 * StorageCipherImplementationGCM, StorageCipherImplementationAES18), so the
 * native app can read what the Flutter app stored.
 *
 * BSD 3-Clause License
 *
 * Copyright 2017 German Saprykin
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * * Redistributions of source code must retain the above copyright notice, this
 *   list of conditions and the following disclaimer.
 *
 * * Redistributions in binary form must reproduce the above copyright notice,
 *   this list of conditions and the following disclaimer in the documentation
 *   and/or other materials provided with the distribution.
 *
 * * Neither the name of the copyright holder nor the names of its
 *   contributors may be used to endorse or promote products derived from
 *   this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
 * FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
 * DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
 * SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
 * CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
 * OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package org.pecha.app.core.migration

import android.content.Context
import android.util.Base64
import java.security.Key
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.AlgorithmParameterSpec
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Reads values the Flutter app wrote with `flutter_secure_storage` (default
 * options, as `SessionTokenStore` and `GuestDeviceKeyStore` used them).
 * Never writes, never creates keys, never deletes: the Flutter files stay
 * for a later release, so a failed move can be retried.
 *
 * Every session was written by 10.x (sessions date from 2026-11, the plugin
 * from 2026-06), whose defaults are an RSA-OAEP-wrapped AES key and AES-GCM
 * values. The cipher pair the plugin recorded decides; the 9.x pair (RSA
 * PKCS#1, AES-CBC) is read too, for a phone the plugin never moved on.
 */
class FlutterSecureStorageReader(context: Context) {
    private val app = context.applicationContext
    private val data = app.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE)
    private val keys = app.getSharedPreferences(KEY_PREFS, Context.MODE_PRIVATE)
    private val config = app.getSharedPreferences("$CONFIG_PREFS:$DATA_PREFS", Context.MODE_PRIVATE)
    private val legacyConfig = app.getSharedPreferences(CONFIG_PREFS, Context.MODE_PRIVATE)

    /** Whether anything is stored under [key], without decrypting it. */
    fun contains(key: String): Boolean = data.contains(prefixed(key))

    /** The value of [key], null when none is stored. Throws when one is stored but cannot be read. */
    fun read(key: String): String? {
        val raw = data.getString(prefixed(key), null) ?: return null
        val bytes = Base64.decode(raw, Base64.DEFAULT)
        val gcm = savedStorageAlgorithm()?.let { it == "AES_GCM_NoPadding" || it == "AES_GCM_NoPadding_BIOMETRIC" } ?: true
        val order = if (gcm) listOf(true, false) else listOf(false, true)
        var first: Exception? = null
        for (useGcm in order) {
            try {
                return String(decrypt(bytes, useGcm), Charsets.UTF_8)
            } catch (e: Exception) {
                if (first == null) first = e
            }
        }
        throw first!!
    }

    private fun prefixed(key: String) = "${KEY_PREFIX}_$key"

    private fun savedStorageAlgorithm(): String? =
        config.getString(ALGORITHM_STORAGE, null) ?: legacyConfig.getString(ALGORITHM_STORAGE, null)

    private fun decrypt(input: ByteArray, gcm: Boolean): ByteArray {
        // The AES key, wrapped by the plugin's RSA key: OAEP for 10.x, PKCS#1 for 9.x.
        val wrapped = keys.getString(if (gcm) GCM_AES_KEY else CBC_AES_KEY, null) ?: error("No wrapped AES key")
        val aesKey = unwrap(Base64.decode(wrapped, Base64.DEFAULT), oaep = gcm && savedKeyAlgorithm() != "RSA_ECB_PKCS1Padding")
        val ivSize = if (gcm) 12 else 16
        val cipher = Cipher.getInstance(if (gcm) "AES/GCM/NoPadding" else "AES/CBC/PKCS7Padding")
        val spec: AlgorithmParameterSpec = if (gcm) GCMParameterSpec(128, input, 0, ivSize) else IvParameterSpec(input, 0, ivSize)
        cipher.init(Cipher.DECRYPT_MODE, aesKey, spec)
        return cipher.doFinal(input, ivSize, input.size - ivSize)
    }

    private fun savedKeyAlgorithm(): String? =
        config.getString(ALGORITHM_KEY, null) ?: legacyConfig.getString(ALGORITHM_KEY, null)

    private fun unwrap(wrapped: ByteArray, oaep: Boolean): Key {
        val alias = app.packageName + if (oaep) ".FlutterSecureStoragePluginKeyOAEP" else ".FlutterSecureStoragePluginKey"
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val privateKey = keyStore.getKey(alias, null) as? PrivateKey ?: error("No Flutter key under its alias")
        val cipher = if (oaep) {
            Cipher.getInstance("RSA/ECB/OAEPPadding", "AndroidKeyStoreBCWorkaround").apply {
                init(Cipher.UNWRAP_MODE, privateKey, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT))
            }
        } else {
            Cipher.getInstance("RSA/ECB/PKCS1Padding", "AndroidKeyStoreBCWorkaround").apply { init(Cipher.UNWRAP_MODE, privateKey) }
        }
        return cipher.unwrap(wrapped, "AES", Cipher.SECRET_KEY)
    }

    private companion object {
        const val DATA_PREFS = "FlutterSecureStorage"
        const val KEY_PREFS = "FlutterSecureKeyStorage"
        const val CONFIG_PREFS = "FlutterSecureStorageConfiguration"
        const val KEY_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIHNlY3VyZSBzdG9yYWdlCg"
        const val ALGORITHM_KEY = "FlutterSecureSAlgorithmKey"
        const val ALGORITHM_STORAGE = "FlutterSecureSAlgorithmStorage"
        const val GCM_AES_KEY = "AESVGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK"
        const val CBC_AES_KEY = "VGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK"
    }
}
