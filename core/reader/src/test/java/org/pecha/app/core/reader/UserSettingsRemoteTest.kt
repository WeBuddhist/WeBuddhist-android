package org.pecha.app.core.reader

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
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

/** `/users/me/settings` as the v1 spec has it: GET and a PATCH that sends only `preferences`. */
class UserSettingsRemoteTest {
    private val server = MockWebServer()
    private lateinit var remote: UserSettingsRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(ErrorInterceptor()).build()
        remote = ApiUserSettingsRemote(
            NetworkModule.retrofit(server.url("/api/v1/").toString(), client, Json { ignoreUnknownKeys = true }).create(UserSettingsApi::class.java),
        )
    }

    @After fun stop() = server.close()

    private fun reply(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    @Test
    fun `fetch reads the settings`() = runTest {
        reply("""{"content_language":"BO","ui_language":"EN","timezone":null,"preferences":{"reader":{"library":{"text_size":3}}}}""")

        val settings = remote.fetch()

        assertEquals("/api/v1/users/me/settings", server.takeRequest().url.encodedPath)
        assertEquals("BO", settings.contentLanguage)
        assertTrue("reader" in settings.preferences)
    }

    @Test
    fun `patch sends only the preferences, a null deleting its key`() = runTest {
        reply("""{"content_language":"EN","preferences":{}}""")
        val preferences = buildJsonObject {
            put("reader", buildJsonObject { put("library", buildJsonObject { put("text_size", 4) }) })
            put("chant_layout", JsonNull)
        }

        remote.patchPreferences(preferences)

        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v1/users/me/settings", request.url.encodedPath)
        assertEquals(buildJsonObject { put("preferences", preferences) }, Json.parseToJsonElement(request.body!!.utf8()).jsonObject)
    }

    @Test
    fun `an answer that is not an object fails instead of reading as empty`() = runTest {
        reply("[]")

        assertTrue(runCatching { remote.fetch() }.exceptionOrNull() is IllegalStateException)
        assertEquals(JsonObject(emptyMap()), UserSettingsResponse.fromJson(JsonObject(emptyMap())).preferences)
    }
}
