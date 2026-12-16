package org.pecha.app.core.plans

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.error.AppException
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.ServerFailure
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule

/**
 * Ported from Flutter `plans_remote_datasource_test.dart` and the
 * datasource group of `day_locked_refusal_test.dart` (WeBuddhist-app
 * d3a07e671), plus routes, queries and bodies as the server sees them.
 */
class PlansRemoteTest {
    private val server = MockWebServer()
    private lateinit var plans: PlansRemote
    private lateinit var userPlans: UserPlansRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(ErrorInterceptor()).build()
        val v1 = NetworkModule.retrofit(server.url("/api/v1/").toString(), client, Json { ignoreUnknownKeys = true }).create(PlansV1Api::class.java)
        plans = ApiPlansRemote(v1)
        userPlans = ApiUserPlansRemote(v1)
    }

    @After fun stop() = server.close()

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun RecordedRequest.route() = method to url.encodedPath

    private fun RecordedRequest.queries(): Map<String, String?> = url.queryParameterNames.associateWith { url.queryParameter(it) }

    private suspend fun failureOf(block: suspend () -> Unit): AppException {
        try {
            block()
        } catch (e: AppException) {
            return e
        }
        fail("expected a failure")
        error("unreachable")
    }

    private val dayLockedBody = """{"detail":{"error":"Forbidden","code":"DAY_LOCKED","lock_mode":"LOCKED_UNTIL","unlocks_at":"2026-12-08T05:00:00Z"}}"""
    private val expectedLock = DayLock(DayLockMode.LOCKED_UNTIL, java.time.Instant.parse("2026-12-08T05:00:00Z"))

    // A failed request keeps its kind

    @Test
    fun `a server error is a server failure without exception text`() = runTest {
        reply("""{"detail":"boom"}""", code = 500)

        val failure = ExceptionMapper.map(failureOf { plans.plans(PlansQuery("en")) }, "getPlans")

        assertTrue(failure is ServerFailure)
        assertFalse(failure.message.contains("Exception"))
    }

    @Test
    fun `no connection is a network failure`() = runTest {
        server.close()

        assertTrue(ExceptionMapper.map(failureOf { plans.plans(PlansQuery("en")) }, "getPlans") is NetworkFailure)
    }

    @Test
    fun `a plan that is not there is not found`() = runTest {
        reply("""{"detail":"Plan not found"}""", code = 404)

        assertTrue(failureOf { plans.plan("missing") } is NotFoundException)
    }

    // Locked days

    @Test
    fun `a refused preview day carries its lock`() = runTest {
        reply(dayLockedBody, code = 403)

        assertEquals(expectedLock, dayLockOf(failureOf { plans.planDay("p1", 4) }))
    }

    @Test
    fun `a refused enrolled day carries its lock`() = runTest {
        reply(dayLockedBody, code = 403)

        assertEquals(expectedLock, dayLockOf(failureOf { userPlans.day("p1", 4) }))
    }

    @Test
    fun `any other 403 is forbidden, without a lock`() = runTest {
        reply("""{"detail":"Forbidden"}""", code = 403)
        val preview = failureOf { plans.planDay("p1", 4) }
        reply("""{"detail":"Forbidden"}""", code = 403)
        val enrolled = failureOf { userPlans.day("p1", 4) }

        assertTrue(preview is AuthorizationException && enrolled is AuthorizationException)
        assertNull(dayLockOf(preview))
        assertNull(dayLockOf(enrolled))
    }

    // Routes

    @Test
    fun `the catalogue sends its query, leaving out a blank search`() = runTest {
        reply("""{"plans":[]}""")

        plans.plans(PlansQuery("bo", search = "", tag = "meditation", skip = 20, limit = 10))

        val request = server.takeRequest()
        assertEquals("GET" to "/api/v1/plans", request.route())
        assertEquals(mapOf("language" to "bo", "tag" to "meditation", "skip" to "20", "limit" to "10"), request.queries())
    }

    @Test
    fun `every plan call goes to its route`() = runTest {
        val routes = mutableListOf<Pair<String, String>>()
        suspend fun route(body: String = "{}", code: Int = 200, call: suspend () -> Unit) {
            reply(body, code)
            call()
            routes += server.takeRequest().route()
        }

        route { plans.plan("p1") }
        route { plans.planDays("p1") }
        route { plans.planDay("p1", 3) }
        route { userPlans.userPlans("en", 0, 20, "s1") }
        route(code = 204, body = "") { userPlans.enroll("p1") }
        route(code = 204, body = "") { userPlans.unenroll("p1") }
        route("[]") { userPlans.progress("p1") }
        route { userPlans.day("p1", 3) }
        route { userPlans.completionStatus("p1") }
        route(code = 204, body = "") { userPlans.completeSubTask("s1") }
        route(code = 204, body = "") { userPlans.completeTask("t1") }
        route(code = 204, body = "") { userPlans.deleteTask("t1") }

        assertEquals(
            listOf(
                "GET" to "/api/v1/plans/p1",
                "GET" to "/api/v1/plans/p1/days",
                "GET" to "/api/v1/plans/p1/days/3",
                "GET" to "/api/v1/users/me/plans",
                "POST" to "/api/v1/users/me/plans",
                "DELETE" to "/api/v1/users/me/plans/p1",
                "GET" to "/api/v1/users/me/plans/p1",
                "GET" to "/api/v1/users/me/plan/p1/days/3",
                "GET" to "/api/v1/users/me/plans/p1/days/completion_status",
                "POST" to "/api/v1/users/me/sub-tasks/s1/complete",
                "POST" to "/api/v1/users/me/tasks/t1/complete",
                "DELETE" to "/api/v1/users/me/task/t1",
            ),
            routes,
        )
    }

    @Test
    fun `enrolling sends the plan id, and the user's plans their page and series`() = runTest {
        reply(code = 204, body = "")
        userPlans.enroll("p1")
        assertEquals(Json.parseToJsonElement("""{"plan_id":"p1"}"""), Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject)

        reply()
        userPlans.userPlans("en", 0, 20, "s1")
        assertEquals(mapOf("language" to "en", "skip" to "0", "limit" to "20", "series_id" to "s1"), server.takeRequest().queries())
    }

    @Test
    fun `a subtask already completed counts as done`() = runTest {
        reply("""{"detail":"already completed"}""", code = 409)

        userPlans.completeSubTask("s1")
    }
}
