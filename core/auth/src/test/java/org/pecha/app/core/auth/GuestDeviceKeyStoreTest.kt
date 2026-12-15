package org.pecha.app.core.auth

import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/features/auth/data/session/guest_device_key_store_test.dart. */
class GuestDeviceKeyStoreTest {
    private val values = FakeSecureValues()

    private fun store() = SecureGuestDeviceKeyStore(values, Random(1))

    @Test
    fun `a key is made once and kept across launches`() = runTest {
        val key = store().readOrCreate()
        assertEquals(SecureGuestDeviceKeyStore.LENGTH, key.length)
        assertTrue(SecureGuestDeviceKeyStore.isValid(key))
        assertEquals(key, store().readOrCreate())
    }

    @Test
    fun `a stored key the backend could not take is replaced`() = runTest {
        values.map[SecureGuestDeviceKeyStore.KEY] = "short"
        assertTrue(SecureGuestDeviceKeyStore.isValid(store().readOrCreate()))
    }

    @Test
    fun `replace makes a new key`() = runTest {
        val s = store()
        val first = s.readOrCreate()
        assertNotEquals(first, s.replace())
    }

    @Test
    fun `a key that could not be stored is not used later`() = runTest {
        val s = store()
        values.failWrites = IllegalStateException("keystore")
        runCatching { s.readOrCreate() }
        values.failWrites = null
        val key = s.readOrCreate()
        assertEquals(key, values.map[SecureGuestDeviceKeyStore.KEY])
    }

    @Test
    fun `a forgotten key is gone, and the next guest gets a new one`() = runTest {
        val s = store()
        val first = s.readOrCreate()
        s.clear()
        assertFalse(SecureGuestDeviceKeyStore.KEY in values.map)
        assertNotEquals(first, s.readOrCreate())
    }
}
