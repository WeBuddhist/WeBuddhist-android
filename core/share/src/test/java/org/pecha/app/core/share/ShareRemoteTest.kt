package org.pecha.app.core.share

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule
import org.pecha.app.core.network.RequestFlags

/** Flutter `share_url_service_test` and `share_count_service_test`. */
class ShareRemoteTest {
    private val server = MockWebServer()
    private val json = NetworkModule.json()
    private var lastRequest: Request? = null

    /** Throws [failure] for the first [failures] calls, counting every call. */
    private class Failing(private val failure: () -> IOException, private val failures: Int) : Interceptor {
        var calls = 0

        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            calls++
            if (calls <= failures) throw failure()
            return chain.proceed(chain.request())
        }
    }

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    private fun api(vararg inner: Interceptor): ShareApi {
        val client = OkHttpClient.Builder()
            .addInterceptor(ErrorInterceptor())
            .addInterceptor { chain -> lastRequest = chain.request(); chain.proceed(chain.request()) }
            .apply { inner.forEach { addInterceptor(it) } }
            .build()
        return NetworkModule.retrofit(server.url("/api/v1/").toString(), client, json).create(ShareApi::class.java)
    }

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json").build())

    private fun countRemote(vararg inner: Interceptor) = ShareCountRemote(api(*inner), retryDelaysMillis = listOf(0, 0, 0))

    private fun service(vararg inner: Interceptor) = RemoteShareCountService(countRemote(*inner))

    @Test
    fun `posts the long url and returns shortUrl`() = runBlocking {
        val long = "https://webuddhist.com/open/group-accumulator/abc?group=def"
        answer("""{"shortUrl":"https://wb.pub/bodho"}""", 201)
        assertEquals("https://wb.pub/bodho", ShareUrlRemote(api()).shortenUrl(long))
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/api/v1/share", sent.url.encodedPath)
        assertEquals(JsonPrimitive(long), json.parseToJsonElement(sent.body!!.utf8()).jsonObject["url"])
    }

    @Test
    fun `a missing shortUrl is an error, and the service falls back to the long url`() = runBlocking {
        answer("{}")
        assertThrows(ServerException::class.java) { runBlocking { ShareUrlRemote(api()).shortenUrl("https://webuddhist.com/open") } }
        answer("{}", 500)
        val long = "https://webuddhist.com/open/plan/plan-1"
        assertEquals(long, ShareUrlService(ShareUrlRemote(api())).shorten(long))
        answer("""{"shortUrl":"https://wb.pub/poem1"}""")
        assertEquals("https://wb.pub/poem1", ShareUrlService(ShareUrlRemote(api())).shorten("  https://webuddhist.com/open/poem/poem-1  "))
    }

    @Test
    fun `the app share message ends with the store link`() = runBlocking {
        answer("""{"shortUrl":"https://wb.pub/app"}""")
        assertEquals("Join me\n\nhttps://wb.pub/app", AppShareService(ShareUrlService(ShareUrlRemote(api()))).buildShareMessage("Join me"))
        val sent = server.takeRequest()
        assertEquals(JsonPrimitive(AppShareService.AIRBRIDGE_TRACKING_LINK), json.parseToJsonElement(sent.body!!.utf8()).jsonObject["url"])
    }

    @Test
    fun `reads a count past the cache`() = runBlocking {
        answer("""{"content_type":"verse","share_count":4,"counted":null}""")
        assertEquals(4, service().fetchCount(ShareSurface.Verse, "v1"))
        val url = server.takeRequest().url
        assertEquals("/api/v1/share/count", url.encodedPath)
        assertEquals("verse", url.queryParameter("content_type"))
        assertEquals("v1", url.queryParameter("content_id"))
        assertTrue(lastRequest!!.tag(RequestFlags::class.java)!!.noCache)
    }

    @Test
    fun `records a share, without the client's retries`() = runBlocking {
        answer("""{"content_type":"post","share_count":5,"counted":true}""", 201)
        assertEquals(5, service().trackShare(ShareSurface.Post, "p1", format = "text", channel = "com.whatsapp"))
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/api/v1/share/track", sent.url.encodedPath)
        val body = json.parseToJsonElement(sent.body!!.utf8()).jsonObject
        assertEquals(
            mapOf("content_type" to "post", "content_id" to "p1", "format" to "text", "platform" to "android", "channel" to "com.whatsapp"),
            body.mapValues { (it.value as JsonPrimitive).content },
        )
        assertTrue(lastRequest!!.tag(RequestFlags::class.java)!!.noRetry)
    }

    @Test
    fun `resends a share that never left the phone`() = runBlocking {
        for (failure in listOf({ ConnectException("refused") }, { SocketTimeoutException("failed to connect to /10.0.0.1 after 10ms") })) {
            answer("""{"share_count":5}""")
            val brief = Failing(failure, failures = 2)
            assertEquals(5, service(brief).trackShare(ShareSurface.Post, "p"))
            assertEquals(3, brief.calls)
            val offline = Failing(failure, failures = 99)
            assertNull(service(offline).trackShare(ShareSurface.Post, "p"))
            assertEquals(4, offline.calls)
            server.takeRequest()
        }
    }

    @Test
    fun `never resends a share that may have arrived`() = runBlocking {
        for (failure in listOf({ SocketTimeoutException("timeout") }, { IOException("unexpected end of stream") })) {
            val failing = Failing(failure, failures = 1)
            assertNull(service(failing).trackShare(ShareSurface.Post, "p"))
            assertEquals(1, failing.calls)
        }
    }

    @Test
    fun `a connection lost after sending is not resent`() = runBlocking {
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        val error = runCatching { countRemote().trackShare(ShareSurface.Post, "p") }.exceptionOrNull()
        assertTrue(error is NetworkException)
        assertFalse((error as NetworkException).notSent)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `drops a blank channel and cuts a long one`() {
        assertNull(RemoteShareCountService.cleanChannel(" "))
        assertEquals(255, RemoteShareCountService.cleanChannel("x".repeat(300))!!.length)
    }

    @Test
    fun `failures come back as null`() = runBlocking {
        answer("{}", 500)
        assertNull(service().fetchCount(ShareSurface.Verse, "v"))
        answer("{}", 500)
        assertNull(service().trackShare(ShareSurface.Verse, "v"))
        answer("{}")
        assertNull(service().fetchCount(ShareSurface.Verse, "v"))
    }
}
