package org.pecha.app.core.plans

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.error.AppException
import org.pecha.app.core.error.AuthenticationException
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule

/**
 * Ported from the remote group of Flutter
 * `series_repository_enrollment_test.dart` (WeBuddhist-app d3a07e671), plus
 * routes, queries and enrolment paging.
 */
class SeriesRemoteTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    private fun remote(token: String? = null): SeriesRemote {
        val client = OkHttpClient.Builder()
            .addInterceptor(ErrorInterceptor())
            .apply { if (token != null) addInterceptor { it.proceed(it.request().newBuilder().header("Authorization", "Bearer $token").build()) } }
            .build()
        return ApiSeriesRemote(NetworkModule.retrofit(server.url("/api/v1/").toString(), client, Json { ignoreUnknownKeys = true }).create(SeriesV1Api::class.java))
    }

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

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

    @Test
    fun `a 403 without a token is an auth error, so it stays queued`() = runTest {
        reply(code = 403, body = """{"detail":"Not authenticated"}""")

        assertTrue(failureOf { remote().enroll("s1") } is AuthenticationException)
    }

    @Test
    fun `a 403 with a token is a refusal`() = runTest {
        reply(code = 403, body = """{"detail":"Not allowed"}""")

        assertTrue(failureOf { remote(token = "t").enroll("s1") } is AuthorizationException)
    }

    @Test
    fun `already enrolled counts as done, and the body names the space only when given`() = runTest {
        reply(code = 409, body = """{"detail":"Already enrolled"}""")
        remote().enroll("s1", groupId = "")
        reply(code = 204, body = "")
        remote().enroll("s1", groupId = "g1")

        assertEquals("""{"series_id":"s1"}""", server.takeRequest().body!!.utf8())
        val second = server.takeRequest()
        assertEquals("POST" to "/api/v1/users/me/series", second.method to second.url.encodedPath)
        assertEquals("""{"series_id":"s1","group_id":"g1"}""", second.body!!.utf8())
    }

    @Test
    fun `series routes and queries`() = runTest {
        val remote = remote()
        reply(); remote.featured("bo", 5)
        reply(); remote.seriesList("bo")
        reply(); remote.seriesPage(SeriesQuery("bo", skip = 10, limit = 5, search = "  mind ", includePrivateJoined = true))
        reply(); remote.seriesPage(SeriesQuery("bo", search = " "))
        reply(); remote.seriesById("s1", "bo")

        val requests = List(5) { server.takeRequest() }
        assertEquals(
            listOf("/api/v1/series/featured", "/api/v1/series", "/api/v1/series", "/api/v1/series", "/api/v1/series/s1"),
            requests.map { it.url.encodedPath },
        )
        assertEquals(mapOf("language" to "bo", "limit" to "5"), requests[0].queries())
        assertEquals(mapOf("language" to "bo"), requests[1].queries())
        assertEquals(mapOf("language" to "bo", "skip" to "10", "limit" to "5", "search" to "mind", "include_private_joined" to "true"), requests[2].queries())
        assertEquals(mapOf("language" to "bo", "skip" to "0", "limit" to "10"), requests[3].queries())
        assertEquals(mapOf("language" to "bo"), requests[4].queries())
    }

    @Test
    fun `enrolments are read page by page`() = runTest {
        val firstPage = (1..50).joinToString(",") { """{"series_id":"s$it"}""" }
        reply("""{"enrollments":[$firstPage],"skip":0,"limit":50,"total":51}""")
        reply("""{"enrollments":[{"series_id":"s51"}],"skip":50,"limit":50,"total":51}""")

        val ids = remote().enrolledSeriesIds()

        assertEquals(51, ids.size)
        assertEquals(listOf("0", "50"), List(2) { server.takeRequest().url.queryParameter("skip") })
    }

    @Test
    fun `a bare list of enrolments is one page`() = runTest {
        reply("""["a","b"]""")

        assertEquals(setOf("a", "b"), remote().enrolledSeriesIds())
        assertEquals(1, server.requestCount)
    }
}
