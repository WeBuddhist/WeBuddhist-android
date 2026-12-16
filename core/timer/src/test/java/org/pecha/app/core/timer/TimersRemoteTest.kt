package org.pecha.app.core.timer

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule
import org.pecha.app.core.network.RequestFlags

/** The timer routes and bodies, as Flutter's datasources send them. */
class TimersRemoteTest {
    private val server = MockWebServer()
    private val flags = mutableListOf<RequestFlags?>()
    private lateinit var remote: TimersRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder()
            .addInterceptor(ErrorInterceptor())
            .addInterceptor { chain -> flags += chain.request().tag(RequestFlags::class.java); chain.proceed(chain.request()) }
            .build()
        remote = ApiTimersRemote(
            NetworkModule.retrofit(server.url("/api/v1/").toString(), client, Json { ignoreUnknownKeys = true }).create(TimersV1Api::class.java),
        )
    }

    @After fun stop() = server.close()

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `timers are read fresh, by page`() = runTest {
        reply("""{"timers":[{"id":"t"}]}""")

        remote.timersJson(skip = 0, limit = 100)

        val request = server.takeRequest()
        assertEquals("/api/v1/timers?skip=0&limit=100", request.url.encodedPath + "?" + request.url.encodedQuery)
        assertTrue(flags.single()!!.noCache)
    }

    @Test
    fun `a timer is created once with both bells on`() = runTest {
        reply("""{"id":"new"}""", 201)

        remote.createUserTimer("20 minutes", "Morning", 1_200_000, null)

        val request = server.takeRequest()
        assertEquals("POST /api/v1/timers/user", "${request.method} ${request.url.encodedPath}")
        assertEquals(
            """{"name":"20 minutes","description":"Morning","duration":1200000,"ambient_sound_id":null,"bell_at_start":true,"bell_at_end":true}""",
            request.body!!.utf8(),
        )
        assertTrue(flags.single()!!.noRetry)
    }

    @Test
    fun `an edit sends the title and a cleared sound`() = runTest {
        reply("""{"id":"t1"}""")

        remote.updateUserTimer("t1", "5 minutes", "", 300_000, null)

        val request = server.takeRequest()
        assertEquals("PUT /api/v1/timers/user/t1", "${request.method} ${request.url.encodedPath}")
        assertEquals("""{"name":"5 minutes","description":"","duration":300000,"ambient_sound_id":null}""", request.body!!.utf8())
    }

    @Test
    fun `delete and stop use the user routes`() = runTest {
        reply(code = 204, body = "")
        reply(code = 201, body = "")

        remote.deleteUserTimer("t1")
        remote.stopUserTimer("t1", 600_000)

        assertEquals("DELETE /api/v1/timers/user/t1", server.takeRequest().let { "${it.method} ${it.url.encodedPath}" })
        val stop = server.takeRequest()
        assertEquals("POST /api/v1/timers/user/timer_stop", "${stop.method} ${stop.url.encodedPath}")
        assertEquals("""{"timer_id":"t1","duration":600000}""", stop.body!!.utf8())
    }

    @Test
    fun `ambient sounds come sorted by display order`() = runTest {
        reply("""{"sounds":[{"id":"b","name":"Rain","url":"u","display_order":2},{"id":"a","name":"Bowl","url":"u","display_order":1,"is_default":true},{"name":"Bare"}]}""")

        val sounds = remote.ambientSounds()

        assertEquals("/api/v1/ambient-sounds", server.takeRequest().url.encodedPath)
        assertEquals(listOf("", "a", "b"), sounds.map { it.id }) // missing order reads as 0
        assertTrue(sounds[1].isDefault)
    }
}
