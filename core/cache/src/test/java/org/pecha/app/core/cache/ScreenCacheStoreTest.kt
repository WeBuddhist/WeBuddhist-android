package org.pecha.app.core.cache

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `test/core/cache/screen_cache/screen_cache_store_test.dart`. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenCacheStoreTest {
    private val dao = FakeScreenCacheDao()
    private var clock = 1_000L

    private fun TestScope.store() = ScreenCacheStore(dao, backgroundScope, now = { clock })

    @Test fun `read misses before save and returns the saved payload`() = runTest {
        val store = store()
        assertNull(store.read("v1:p:en:x"))
        assertTrue(store.save("v1:p:en:x", """{"a":1}"""))
        assertEquals("""{"a":1}""", store.read("v1:p:en:x"))
    }

    @Test fun `identical save writes nothing and observers see only real changes`() = runTest {
        val store = store()
        val key = "v1:p:en:x"
        val seen = mutableListOf<String?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.observe(key).collect { seen += it } }

        assertTrue(store.save(key, "a"))
        assertFalse(store.save(key, "a"))
        assertTrue(store.save(key, "b"))
        runCurrent()
        assertEquals(listOf(null, "a", "b"), seen)
    }

    @Test fun `remove drops the entry`() = runTest {
        val store = store()
        store.save("v1:p:en:x", "a")
        store.remove("v1:p:en:x")
        assertNull(store.read("v1:p:en:x"))
    }

    @Test fun `revalidate shares one fetch between concurrent callers`() = runTest {
        val store = store()
        val gate = CompletableDeferred<String>()
        var calls = 0
        val fetch: suspend () -> String = { calls++; gate.await() }

        val first = async { store.revalidate("k", fetch) }
        val second = async { store.revalidate("k", fetch) }
        runCurrent()
        assertEquals(1, calls)

        gate.complete("""{"v":1}""")
        assertEquals("""{"v":1}""", first.await())
        assertEquals("""{"v":1}""", second.await())
        assertEquals("""{"v":1}""", store.read("k"))

        store.revalidate("k") { calls++; "again" }
        assertEquals(2, calls)
    }

    @Test fun `revalidate error reaches every awaiter and clears the slot`() = runTest {
        val store = store()
        val gate = CompletableDeferred<String>()
        val first = async { runCatching { store.revalidate("k") { gate.await() } } }
        val second = async { runCatching { store.revalidate("k") { gate.await() } } }
        runCurrent()
        gate.completeExceptionally(IllegalStateException("offline"))
        assertTrue(first.await().exceptionOrNull() is IllegalStateException)
        assertTrue(second.await().exceptionOrNull() is IllegalStateException)

        assertEquals("ok", store.revalidate("k") { "ok" })
    }

    @Test fun `a key group keeps only its most recent entries`() = runTest {
        val store = store()
        for (i in 0 until 52) store.save("v1:p:en:text_details:t$i", """{"i":$i}""")
        assertNull(store.read("v1:p:en:text_details:t0"))
        assertNull(store.read("v1:p:en:text_details:t1"))
        assertNotNull(store.read("v1:p:en:text_details:t2"))
        assertNotNull(store.read("v1:p:en:text_details:t51"))
        assertNull(store.read("v1:p:bo:text_details:t0"))

        // Reading keeps an entry alive across later writes.
        store.read("v1:p:en:text_details:t2")
        store.save("v1:p:en:text_details:t52", """{"i":52}""")
        assertNotNull(store.read("v1:p:en:text_details:t2"))
        assertNull(store.read("v1:p:en:text_details:t3"))
    }

    @Test fun `the recency order survives a reopen`() = runTest {
        val store = store()
        for (i in 0 until 50) store.save("v1:p:en:text_details:t$i", """{"i":$i}""")
        store.read("v1:p:en:text_details:t0")

        val reopened = ScreenCacheStore(dao, backgroundScope, now = { clock })
        reopened.save("v1:p:en:text_details:t50", """{"i":50}""")
        assertNotNull(reopened.read("v1:p:en:text_details:t0"))
        assertNull(reopened.read("v1:p:en:text_details:t1"))
    }

    @Test fun `groupOf parses public and user keys`() {
        assertEquals("v1:p:en:recitations", ScreenCacheStore.groupOf("v1:p:en:recitations"))
        assertEquals("v1:u:u1:en:group_profile", ScreenCacheStore.groupOf("v1:u:u1:en:group_profile:g1"))
        assertNull(ScreenCacheStore.groupOf("v1:u:u1:en"))
        assertNull(ScreenCacheStore.groupOf("k"))
    }

    @Test fun `a failed save still returns the fetched payload`() = runTest {
        dao.failWrites = IllegalStateException("full")
        assertEquals("""{"ok":1}""", store().revalidate("k") { """{"ok":1}""" })
    }

    @Test fun `a direct save on a full disk reports false instead of throwing`() = runTest {
        dao.failWrites = IllegalStateException("full")
        assertFalse(store().save("k", "{}"))
        assertFalse(store().update("k") { "{}" })
    }

    @Test fun `update rewrites the entry, and skips a missing one or a null result`() = runTest {
        val store = store()
        assertFalse(store.update("k") { "never" })
        assertNull(dao.entries["k"])
        store.save("k", "1")
        assertTrue(store.update("k") { (it.toInt() + 1).toString() })
        assertFalse(store.update("k") { null })
        assertEquals("2", dao.entries["k"])
    }

    @Test fun `a fetched payload reaches fresh listeners`() = runTest {
        val store = store()
        val seen = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.fresh("k").collect { seen += it } }
        store.revalidate("k") { "one" }
        store.revalidate("other") { "two" }
        runCurrent()
        assertEquals(listOf("one"), seen)
    }

    @Test fun `keys are built as Flutter builds them`() {
        assertEquals("v1:p:en:recitations", ScreenCacheKey.public("recitations", "en"))
        assertEquals("v1:u:u1:bo:group_profile:v2:g1", ScreenCacheKey.user("group_profile", "u1", "bo", version = 2, params = listOf("g1")))
        assertEquals("v1:u:anon:en:group_profile", ScreenCacheKey.user("group_profile", null, "en"))
        assertEquals("v1:u:anon:en:group_profile", ScreenCacheKey.user("group_profile", "", "en"))
    }
}
