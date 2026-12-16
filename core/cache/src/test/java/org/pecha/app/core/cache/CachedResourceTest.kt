package org.pecha.app.core.cache

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.error.CacheFailure
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.Outcome

/** Ported from Flutter `test/core/cache/screen_cache/screen_cache_source_test.dart`. */
@OptIn(ExperimentalCoroutinesApi::class)
class CachedResourceTest {
    private val key = "v1:p:en:thing"
    private val dao = FakeScreenCacheDao()
    private val responses = ArrayDeque<JsonElement>()
    private var fetchCalls = 0

    private fun v(value: String): JsonObject = buildJsonObject { put("v", value) }

    private fun TestScope.resource(fetch: (suspend () -> JsonElement)? = null) = CachedResource(
        store = ScreenCacheStore(dao, backgroundScope),
        key = key,
        fetchJson = fetch ?: {
            fetchCalls++
            responses.removeFirstOrNull() ?: throw NetworkException("offline")
        },
        fromJson = { (it.jsonObject["v"] as JsonPrimitive).content },
        failureMessage = "Unable to load thing",
    )

    private fun TestScope.collect(resource: CachedResource<String>): List<Outcome<String>> {
        val events = mutableListOf<Outcome<String>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { resource.watch().collect { events += it } }
        runCurrent()
        return events
    }

    private fun ok(value: String) = Outcome.Success(value)

    @Test fun `first load fetches, saves and renders`() = runTest {
        responses += v("fresh")
        assertEquals(listOf(ok("fresh")), collect(resource()))
        assertEquals("""{"v":"fresh"}""", dao.entries[key])
    }

    @Test fun `first load failure is an error, a later refresh recovers`() = runTest {
        val res = resource()
        val events = collect(res)
        assertTrue((events.single() as Outcome.Error).failure is NetworkFailure)

        responses += v("fresh")
        assertEquals(ok("fresh"), res.refresh())
        runCurrent()
        assertEquals(ok("fresh"), events.last())
    }

    @Test fun `the stored value shows first and a changed response replaces it`() = runTest {
        dao.put(key, """{"v":"old"}""")
        responses += v("new")
        assertEquals(listOf(ok("old"), ok("new")), collect(resource()))
    }

    @Test fun `an unchanged response emits nothing after the stored value`() = runTest {
        dao.put(key, """{"v":"same"}""")
        responses += v("same")
        assertEquals(listOf(ok("same")), collect(resource()))
        assertEquals(1, fetchCalls)
    }

    @Test fun `a failed background fetch keeps the stored value silently`() = runTest {
        dao.put(key, """{"v":"old"}""")
        assertEquals(listOf(ok("old")), collect(resource()))
    }

    @Test fun `an unreadable stored row is dropped and treated as a miss`() = runTest {
        dao.put(key, "not json")
        responses += v("fresh")
        assertEquals(listOf(ok("fresh")), collect(resource()))
        assertEquals(1, fetchCalls)
        assertEquals("""{"v":"fresh"}""", dao.entries[key])
    }

    @Test fun `a write from elsewhere reaches an open stream`() = runTest {
        dao.put(key, """{"v":"old"}""")
        responses += v("old")
        val res = resource()
        val events = collect(res)
        res.store.save(key, """{"v":"pushed"}""")
        runCurrent()
        assertEquals(ok("pushed"), events.last())
    }

    @Test fun `an unreadable response keeps the stored value`() = runTest {
        dao.put(key, """{"v":"old"}""")
        responses += buildJsonObject { put("other", 1) }
        assertEquals(listOf(ok("old")), collect(resource()))
        assertEquals("""{"v":"old"}""", dao.entries[key])
    }

    @Test fun `an unreadable first response is a failure, not a hang`() = runTest {
        responses += buildJsonObject { put("other", 1) }
        val events = collect(resource())
        assertTrue((events.single() as Outcome.Error).failure is CacheFailure)
        assertNull(dao.entries[key])
    }

    @Test fun `refresh returns the mapped failure when the fetch throws`() = runTest {
        assertTrue((resource().refresh() as Outcome.Error).failure is NetworkFailure)
    }

    @Test fun `a refresh the store cannot keep still reaches the open stream`() = runTest {
        dao.failWrites = IllegalStateException("full")
        val res = resource()
        val events = collect(res)
        assertTrue(events.single() is Outcome.Error)

        responses += v("fresh")
        assertEquals(ok("fresh"), res.refresh())
        runCurrent()
        assertEquals(ok("fresh"), events.last())
        assertTrue(dao.entries.isEmpty())
    }

    @Test fun `watch and a concurrent refresh share one fetch`() = runTest {
        val gate = CompletableDeferred<JsonElement>()
        var calls = 0
        val res = resource { calls++; gate.await() }
        val events = collect(res)
        val refreshed = async { res.refresh() }
        runCurrent()
        gate.complete(v("once"))
        assertEquals(ok("once"), refreshed.await())
        runCurrent()
        assertEquals(1, calls)
        assertEquals(listOf(ok("once")), events)
    }

    @Test fun `read gives the stored value`() = runTest {
        dao.put(key, """{"v":"old"}""")
        assertEquals("old", resource().read())
    }

    @Test fun `stored follows writes without fetching, and settles`() = runTest {
        dao.put(key, """{"v":"a"}""")
        val resource = resource()
        val seen = mutableListOf<String>()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { resource.stored().collect { seen += it } }

        dao.put(key, """{"v":"b"}""")
        dao.put(key, """{"v":"b"}""", usedAt = 9)
        runCurrent()
        job.cancel()

        assertEquals(listOf("a", "b"), seen)
        assertEquals(0, fetchCalls)
    }
}
