package org.pecha.app.core.plans

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationException
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.AuthorizationFailure
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.NotFoundFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.error.ServerFailure
import org.pecha.app.core.error.ValidationException

/**
 * Ported from Flutter `series_repository_enrollment_test.dart`
 * (WeBuddhist-app d3a07e671), plus the stored series and enrolments.
 */
class SeriesRepositoryTest {
    private val remote = FakeSeriesRemote()
    private val dao = FakeScreenCacheDao()
    private val pending = FakePendingSeriesEnrollmentDao()
    private var userId: String? = "user-1"

    private val enrollmentsKey = ScreenCacheKey.user("series_enrollments", "user-1", "all")

    private fun TestScope.repository() =
        SeriesRepository(remote, ScreenCacheStore(dao, backgroundScope), pending, currentUserId = { userId }, nowMs = { 1_000 })

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun Outcome<*>.failure() = (this as Outcome.Error).failure

    /** As Flutter's fake: what is queued, and what is shown as enrolled (null: nothing stored). */
    private var queued: Set<String>
        get() = pending.of("user-1")
        set(ids) {
            pending.rows.clear()
            ids.forEach { pending.rows += PendingSeriesEnrollmentRow("user-1", it, 0) }
        }

    private var enrolled: Set<String>?
        get() = dao.entries[enrollmentsKey]?.let { raw -> Json.parseToJsonElement(raw).jsonArray.map { it.jsonPrimitive.content }.toSet() }
        set(ids) {
            if (ids != null) dao.put(enrollmentsKey, ids.sorted().joinToString(",", "[", "]") { "\"$it\"" })
        }

    // enroll

    @Test
    fun `success clears the queue and keeps the enrolment`() = runTest {
        val result = repository().enroll("s1")

        assertEquals(Outcome.Success(Unit), result)
        assertEquals(emptySet<String>(), queued)
        assertEquals(setOf("s1"), enrolled)
    }

    @Test
    fun `offline personal enrolment stays queued and reports success`() = runTest {
        remote.enrollErrors["s1"] = NetworkException("No internet connection")

        val result = repository().enroll("s1")

        assertEquals(Outcome.Success(Unit), result)
        assertEquals(setOf("s1"), queued)
        assertEquals(setOf("s1"), enrolled)
    }

    @Test
    fun `a server rejection is reported and undone locally`() = runTest {
        remote.enrollErrors["s1"] = ServerException("Failed: 500", 500)

        val result = repository().enroll("s1")

        assertTrue(result.failure() is ServerFailure)
        assertEquals(emptySet<String>(), queued)
        assertEquals(emptySet<String>(), enrolled)
    }

    @Test
    fun `an offline space enrolment fails instead of queueing`() = runTest {
        remote.enrollErrors["s1"] = NetworkException("No internet connection")

        val result = repository().enroll("s1", groupId = "g1")

        assertTrue(result.failure() is NetworkFailure)
        assertEquals(emptySet<String>(), queued)
        assertNull(enrolled)
    }

    @Test
    fun `a failed space attempt keeps a queued personal enrolment`() = runTest {
        queued = setOf("s1")
        enrolled = setOf("s1")
        remote.enrollErrors["s1"] = ServerException("Failed: 500", 500)

        val result = repository().enroll("s1", groupId = "g1")

        assertTrue(result is Outcome.Error)
        assertEquals(setOf("s1"), queued)
        assertEquals(setOf("s1"), enrolled)
    }

    @Test
    fun `a space enrolment is never in the queue while it is sent`() = runTest {
        var queuedDuringRequest: Set<String>? = null
        remote.onEnroll = { _, _ -> queuedDuringRequest = queued }

        val result = repository().enroll("s1", groupId = "g1")

        assertEquals(Outcome.Success(Unit), result)
        assertEquals(emptySet<String>(), queuedDuringRequest)
        assertEquals(listOf("enroll s1 g1"), remote.calls)
        assertEquals(setOf("s1"), enrolled)
    }

    @Test
    fun `a space enrolment that succeeds clears a queued personal one`() = runTest {
        queued = setOf("s1")
        enrolled = setOf("s1")

        repository().enroll("s1", groupId = "g1")

        assertEquals(emptySet<String>(), queued)
        assertEquals(setOf("s1"), enrolled)
    }

    @Test
    fun `a server error keeps an enrolment that was already queued`() = runTest {
        queued = setOf("s1")
        enrolled = setOf("s1")
        remote.enrollErrors["s1"] = ServerException("Failed: 500", 500)

        val result = repository().enroll("s1")

        assertTrue(result is Outcome.Error)
        assertEquals(setOf("s1"), queued)
        assertEquals(setOf("s1"), enrolled)
    }

    @Test
    fun `a refusal drops an enrolment that was already queued`() = runTest {
        queued = setOf("s1")
        enrolled = setOf("s1")
        remote.enrollErrors["s1"] = AuthorizationException("Forbidden")

        val result = repository().enroll("s1")

        assertTrue(result.failure() is AuthorizationFailure)
        assertEquals(emptySet<String>(), queued)
        assertEquals(emptySet<String>(), enrolled)
    }

    @Test
    fun `a failed retry keeps an enrolment the user already had`() = runTest {
        enrolled = setOf("s1")
        remote.enrollErrors["s1"] = ServerException("Failed: 500", 500)

        repository().enroll("s1")

        assertEquals(setOf("s1"), enrolled)
    }

    // flushPendingEnrollments

    @Test
    fun `a rejected series does not block the ones after it`() = runTest {
        queued = setOf("a", "b")
        enrolled = setOf("a", "b")
        remote.enrollErrors["a"] = ServerException("Failed: 500", 500)

        repository().flushPendingEnrollments()

        assertEquals(listOf("enroll a null", "enroll b null"), remote.calls)
        assertEquals(setOf("a"), queued)
    }

    @Test
    fun `a deleted series is dropped from the queue and enrolments`() = runTest {
        queued = setOf("gone")
        enrolled = setOf("gone")
        remote.enrollErrors["gone"] = NotFoundException("Series not found")

        repository().flushPendingEnrollments()

        assertEquals(emptySet<String>(), queued)
        assertEquals(emptySet<String>(), enrolled)
    }

    @Test
    fun `a refused series is dropped instead of retried forever`() = runTest {
        queued = setOf("a", "b")
        enrolled = setOf("a", "b")
        remote.enrollErrors["a"] = ValidationException("Failed: 400", statusCode = 400)

        repository().flushPendingEnrollments()

        assertEquals(emptySet<String>(), queued)
        assertEquals(setOf("b"), enrolled)
    }

    @Test
    fun `an auth error keeps everything queued`() = runTest {
        queued = setOf("a", "b")
        enrolled = setOf("a", "b")
        remote.enrollErrors["a"] = AuthenticationException("Unauthorized")

        repository().flushPendingEnrollments()

        assertEquals(setOf("a", "b"), queued)
        assertEquals(setOf("a", "b"), enrolled)
    }

    @Test
    fun `still offline stops and keeps everything queued`() = runTest {
        queued = setOf("a", "b")
        remote.enrollErrors["a"] = NetworkException("No internet connection")

        repository().flushPendingEnrollments()

        assertEquals(1, remote.calls.size)
        assertEquals(setOf("a", "b"), queued)
    }

    // Stored enrolments

    @Test
    fun `fetching enrolments sends the queue first and keeps queued ones`() = runTest {
        queued = setOf("a", "b")
        remote.enrollErrors["b"] = ServerException("Failed: 500", 500)
        remote.onEnrolledSeriesIds = { setOf("a", "c") }

        val ids = (repository().refreshEnrollments() as Outcome.Success).value

        assertEquals(listOf("enroll a null", "enroll b null", "enrolledSeriesIds"), remote.calls)
        assertEquals(setOf("a", "b", "c"), ids)
        assertEquals(setOf("a", "b", "c"), enrolled)
    }

    @Test
    fun `signed out, nothing is read, sent or queued`() = runTest {
        userId = null
        val repository = repository()

        assertTrue(repository.watchEnrollments().first().failure() is AuthenticationFailure)
        assertTrue(repository.enroll("s1").failure() is AuthenticationFailure)
        repository.flushPendingEnrollments()
        assertEquals(emptyList<String>(), remote.calls)
        assertTrue(pending.rows.isEmpty())
    }

    @Test
    fun `each account has its own queue`() = runTest {
        remote.enrollErrors["s1"] = NetworkException("offline")
        val repository = repository()
        repository.enroll("s1")
        userId = "user-2"
        remote.enrollErrors.clear()
        remote.calls.clear()

        repository.flushPendingEnrollments()

        assertEquals(emptyList<String>(), remote.calls)
        assertEquals(setOf("s1"), queued)
    }

    // Stored series

    @Test
    fun `a stored series without its plans waits for the detail`() = runTest {
        dao.put(ScreenCacheKey.public("series", "en", params = listOf("s1")), """{"id":"s1","plan_count":2,"metadata":{"title":"Old","language":"en"}}""")
        remote.onSeriesById = { _, _ -> json("""{"id":"s1","metadata":{"title":"New","language":"en"},"plans":[{"id":"p1"},{"id":"p2"}]}""") }

        val first = repository().watchSeries("s1", "en").first()

        assertEquals("New", (first as Outcome.Success).value.title)
    }

    @Test
    fun `a stored series without its plans gives the failure when the detail fails`() = runTest {
        dao.put(ScreenCacheKey.public("series", "en", params = listOf("s1")), """{"id":"s1","plan_count":2}""")
        remote.onSeriesById = { _, _ -> throw NetworkException("offline") }

        assertTrue(repository().watchSeries("s1", "en").first().failure() is NetworkFailure)
    }

    @Test
    fun `after the failure, the stored series without its plans is still not shown`() = runTest {
        dao.put(ScreenCacheKey.public("series", "en", params = listOf("s1")), """{"id":"s1","plan_count":2,"metadata":{"title":"Old","language":"en"}}""")
        remote.onSeriesById = { _, _ -> throw NetworkException("offline") }
        val seen = mutableListOf<Outcome<Series>>()

        backgroundScope.launch { repository().watchSeries("s1", "en").collect { seen += it } }
        runCurrent()

        assertEquals(1, seen.size)
        assertTrue(seen.single().failure() is NetworkFailure)
    }

    @Test
    fun `a stored series with its plans shows first`() = runTest {
        dao.put(ScreenCacheKey.public("series", "en", params = listOf("s1")), """{"id":"s1","metadata":{"title":"Old","language":"en"},"plans":[{"id":"p1"}]}""")
        remote.onSeriesById = { _, _ -> json("""{"id":"s1","metadata":{"title":"New","language":"en"},"plans":[{"id":"p1"}]}""") }

        val titles = repository().watchSeries("s1", "en").take(2).toList().map { (it as Outcome.Success).value.title }

        assertEquals(listOf("Old", "New"), titles)
    }

    @Test
    fun `a series the server does not have is not asked for again`() = runTest {
        remote.onSeriesById = { _, _ -> throw NotFoundException("Series not found") }
        val repository = repository()

        assertTrue(repository.refreshSeries("gone", "en").failure() is NotFoundFailure)
        assertTrue(repository.refreshSeries("gone", "en").failure() is NotFoundFailure)
        repository.refreshSeries("gone", "bo")

        assertEquals(listOf("seriesById gone en", "seriesById gone bo"), remote.calls)
    }

    @Test
    fun `featured series are stored per language and limit`() = runTest {
        remote.onFeatured = { _, _ -> json("""{"series":[{"id":"s1","metadata":[{"title":"Sems","language":"bo"},{"title":"Mind","language":"en"}]},{"metadata":{}}]}""") }

        val series = (repository().refreshFeatured("bo", 5) as Outcome.Success).value

        assertEquals(listOf("Sems"), series.map { it.title })
        assertTrue(dao.entries.containsKey(ScreenCacheKey.public("featured_series", "bo", params = listOf("5"))))
    }
}
