package org.pecha.app.core.auth

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Ported from Flutter test/features/auth/data/session/session_token_store_test.dart. */
class SessionTokenStoreTest {
    private val values = FakeSecureValues()
    private val pair = SessionTokens("access", "refresh")

    private fun store(server: String = "production") = SecureSessionTokenStore(values, server)

    @Test
    fun `nothing stored reads as no session`() = runTest { assertNull(store().read()) }

    @Test
    fun `a written pair is read back by a new store (next launch)`() = runTest {
        store().write(pair)
        assertEquals(pair, store().read())
    }

    @Test
    fun `the pair is one stored value, so it is replaced whole`() = runTest {
        store().write(pair)
        store().write(SessionTokens("a2", "r2"))
        assertEquals(setOf(SecureSessionTokenStore.KEY), values.map.keys)
        assertEquals(SessionTokens("a2", "r2"), store().read())
    }

    @Test
    fun `clear removes the session for the next launch too`() = runTest {
        store().write(pair)
        store().clear()
        assertNull(store().read())
    }

    @Test
    fun `a stored value that is not a complete pair is no session`() = runTest {
        for (bad in listOf("not json", "[]", """{"access_token":"a","server":"production"}""", """{"access_token":"","refresh_token":"r","server":"production"}""")) {
            values.map[SecureSessionTokenStore.KEY] = bad
            assertNull(bad, store().read())
        }
    }

    @Test
    fun `later reads come from memory, not the keystore`() = runTest {
        val s = store()
        s.write(pair)
        s.read()
        s.read()
        assertEquals(0, values.reads)
    }

    @Test
    fun `a build for another server sees no session, and removes it`() = runTest {
        store("development").write(pair)
        assertNull(store("production").read())
        assertFalse(SecureSessionTokenStore.KEY in values.map)
    }

    @Test
    fun `going back does not bring the removed session back`() = runTest {
        store("development").write(pair)
        store("production").read()
        assertNull(store("development").read())
    }

    @Test
    fun `a session saved before sessions named their server is removed`() = runTest {
        values.map[SecureSessionTokenStore.KEY] = """{"access_token":"a","refresh_token":"r"}"""
        assertNull(store().read())
        assertFalse(SecureSessionTokenStore.KEY in values.map)
    }

    @Test
    fun `the same server keeps its session`() = runTest {
        store("staging").write(pair)
        assertEquals(pair, store("staging").read())
    }

    @Test
    fun `a failed keystore write still leaves the session usable in memory`() = runTest {
        val s = store()
        values.failWrites = IllegalStateException("keystore")
        runCatching { s.write(pair) }
        assertEquals(pair, s.read())
    }
}
