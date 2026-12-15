package org.pecha.app.core.traditions

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.network.NetworkModule

/** Ported from Flutter `tradition_tag_ids_test.dart` and `traditions_catalog_test.dart`, plus the user endpoints. */
class TraditionsTest {
    private val catalog = listOf(
        Tradition("chinese", "Mahayana", libraryTagId = "TAG_CH"),
        Tradition("pali", "Theravada", libraryTagId = "TAG_PA"),
        Tradition("tibetan", "Vajrayana", libraryTagId = "TAG_TI"),
    )

    private fun resolve(vararg codes: String, catalog: List<Tradition> = this.catalog) = resolveTraditionTagIds(catalog, codes.toSet())

    @Test
    fun `one tradition gives its tag`() = assertEquals(listOf("TAG_TI"), resolve("tibetan"))

    @Test
    fun `two traditions give both tags in catalogue order`() = assertEquals(listOf("TAG_PA", "TAG_TI"), resolve("tibetan", "pali"))

    @Test
    fun `nothing selected means no filter`() = assertEquals(emptyList<String>(), resolve())

    @Test
    fun `every tagged tradition selected means no filter`() = assertEquals(emptyList<String>(), resolve("chinese", "pali", "tibetan"))

    @Test
    fun `a selected code missing from the catalogue is ignored`() {
        assertEquals(listOf("TAG_TI"), resolve("tibetan", "zen"))
        assertEquals(emptyList<String>(), resolve("zen"))
    }

    @Test
    fun `traditions without a tag cannot filter`() {
        val catalog = listOf(
            Tradition("chinese", "Mahayana"),
            Tradition("pali", "Theravada", libraryTagId = "TAG_PA"),
            Tradition("tibetan", "Vajrayana", libraryTagId = "TAG_TI"),
        )
        // Chinese has no tag: picking it with Tibetan filters by Tibetan alone.
        assertEquals(listOf("TAG_TI"), resolve("chinese", "tibetan", catalog = catalog))
        // Both tagged traditions picked is "everything" even with Chinese out.
        assertEquals(emptyList<String>(), resolve("pali", "tibetan", catalog = catalog))
        assertEquals(emptyList<String>(), resolve("chinese", catalog = catalog))
    }

    @Test
    fun `a catalogue with no tags at all (dev) never filters`() {
        val catalog = listOf(Tradition("pali", "Theravada"), Tradition("tibetan", "Vajrayana"))
        assertEquals(emptyList<String>(), resolve("tibetan", catalog = catalog))
    }

    // Flutter's "the result cannot be mutated" holds by type here: List is read-only.

    private val server = MockWebServer()
    private lateinit var remote: TraditionsRemote

    @Before
    fun start() {
        server.start()
        val retrofit = NetworkModule.retrofit(server.url("/api/v1/").toString(), OkHttpClient(), Json { ignoreUnknownKeys = true })
        remote = ApiTraditionsRemote(retrofit.create(TraditionsApi::class.java))
    }

    @After fun stop() = server.close()

    private fun reply(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `parses the catalogue as served by GET traditions`() = runTest {
        reply(
            """{"traditions":[
              {"code":"chinese","name":"Mahayana","regions":["China","Korea"],"library_tag_id":"TAG_CH"},
              {"code":"pali","name":"Theravada","regions":["Sri Lanka"],"library_tag_id":null},
              {"code":"tibetan","name":"Vajrayana","library_tag_id":""}
            ]}""",
        )
        val traditions = remote.catalog()

        val request = server.takeRequest()
        assertEquals("/api/v1/traditions", request.url.encodedPath)
        assertNull(request.url.query)
        assertEquals(listOf("chinese", "pali", "tibetan"), traditions.map { it.code })
        assertEquals("Mahayana", traditions[0].name)
        assertEquals(listOf("China", "Korea"), traditions[0].regions)
        assertEquals("TAG_CH", traditions[0].libraryTagId)
        // Unset in the CMS (dev) and blank both read as "no tag".
        assertNull(traditions[1].libraryTagId)
        assertNull(traditions[2].libraryTagId)
        assertTrue(traditions[2].regions.isEmpty())
    }

    @Test
    fun `a tradition without a code is skipped, a bad body throws`() = runTest {
        reply("""{"traditions":[{"name":"x"},{"code":"pali"}]}""")
        assertEquals(listOf(Tradition("pali", "")), remote.catalog())
        reply("""{"traditions":"nope"}""")
        try {
            remote.catalog()
            fail("expected a format error")
        } catch (_: TraditionsFormatException) {
        }
    }

    @Test
    fun `user traditions are read with the language, and items missing an id or code are skipped`() = runTest {
        reply(
            """{"traditions":[
              {"id":"u1","tradition_code":"tibetan","tradition_name":"Vajrayana","created_at":"2026-01-01T00:00:00Z"},
              {"id":"","tradition_code":"pali"},
              {"id":"u3"},
              {"id":"u4","tradition_code":"pali"}
            ]}""",
        )
        val list = remote.userTraditions("bo")
        val request = server.takeRequest()
        assertEquals("/api/v1/users/me/traditions", request.url.encodedPath)
        assertEquals("bo", request.url.queryParameter("language"))
        assertEquals(listOf(UserTradition("u1", "tibetan", "Vajrayana"), UserTradition("u4", "pali", "")), list)
    }

    @Test
    fun `save posts the code and delete takes the user tradition id`() = runTest {
        reply("""{"id":"u1","tradition_code":"pali","tradition_name":"Theravada","created_at":"x"}""", code = 201)
        remote.save("pali")
        server.takeRequest().let {
            assertEquals("POST", it.method)
            assertEquals("/api/v1/users/me/traditions", it.url.encodedPath)
            assertEquals("""{"tradition_code":"pali"}""", it.body?.utf8())
        }
        reply("", code = 204)
        remote.delete("u1")
        server.takeRequest().let {
            assertEquals("DELETE", it.method)
            assertEquals("/api/v1/users/me/traditions/u1", it.url.encodedPath)
        }
    }

    @Test
    fun `onboarding paths come in pali, chinese, tibetan order and need a paths map`() = runTest {
        reply(
            """{"title":"t","subtitle":"s","option_intro":"o","footer":"f","paths":{
              "tibetan":{"title":"Vajrayana","description":"d3"},
              "pali":{"title":"Theravada","description":"d1"},
              "zen":{"title":"Zen","description":"?"}
            }}""",
        )
        val paths = remote.onboardingPaths("en")
        assertEquals("en", server.takeRequest().url.queryParameter("language"))
        assertEquals(listOf(TraditionPath("pali", "Theravada", "d1"), TraditionPath("tibetan", "Vajrayana", "d3")), paths)

        reply("""{"title":"t"}""")
        try {
            remote.onboardingPaths("en")
            fail("expected a format error")
        } catch (_: TraditionsFormatException) {
        }
    }
}
