package org.pecha.app.core.mala

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule
import org.pecha.app.core.network.RequestFlags

/**
 * Ported from Flutter `mala_remote_datasource_test.dart` and
 * `mala_appearance_remote_datasource_test.dart` (WeBuddhist-app d3a07e671),
 * plus the counts, a space's malas and requests as the server sees them.
 */
class MalaRemoteTest {
    private val server = MockWebServer()
    private val flags = mutableListOf<RequestFlags?>()
    private lateinit var mala: MalaRemote
    private lateinit var appearance: MalaAppearanceRemote
    private lateinit var spaces: SpaceMantraRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder()
            .addInterceptor(ErrorInterceptor())
            .addInterceptor { chain -> flags += chain.request().tag(RequestFlags::class.java); chain.proceed(chain.request()) }
            .build()
        val json = Json { ignoreUnknownKeys = true }
        val v1 = NetworkModule.retrofit(server.url("/api/v1/").toString(), client, json).create(MalaV1Api::class.java)
        val v2 = NetworkModule.retrofit(server.url("/api/v2/").toString(), client, json).create(MalaV2Api::class.java)
        mala = ApiMalaRemote(v1, v2)
        appearance = ApiMalaAppearanceRemote(v2)
        spaces = ApiSpaceMantraRemote(v2)
    }

    @After fun stop() = server.close()

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun RecordedRequest.queries(): Map<String, String?> = url.queryParameterNames.associateWith { url.queryParameter(it) }

    private fun RecordedRequest.json() = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private fun row(id: String, lastUsedAt: String? = null) =
        """{"id":"$id","mantra":{"id":"m-$id","mantra":"om"},"space_id":null,"last_used_at":${lastUsedAt?.let { "\"$it\"" } ?: "null"}}"""

    // The catalogue

    @Test
    fun `the catalogue comes from v2 accumulations, platform owned`() = runTest {
        reply("""{"accumulators":[${row("a")},${row("b", "2026-11-18T07:42:10+00:00")}],"total":2,"skip":0,"limit":100,"last_used_id":"b"}""")

        val page = PresetsPage.fromJson(mala.presetsJson(language = "bo", search = " tara "))

        val request = server.takeRequest()
        assertEquals("/api/v2/accumulations", request.url.encodedPath)
        assertEquals(mapOf("owner_type" to "platform", "skip" to "0", "limit" to "100", "language" to "bo", "search" to "tara"), request.queries())
        assertTrue(flags.single()!!.noCache)
        assertEquals(listOf("a", "b"), page.presets.map { it.presetId })
        assertNull(page.presets.first().lastUsedAt)
        assertEquals(java.time.Instant.parse("2026-11-18T07:42:10Z"), page.presets.last().lastUsedAt)
        assertEquals("b", page.lastUsedId)
    }

    @Test
    fun `includeRecitations asks for the text-linked presets too, signed in`() = runTest {
        reply("""{"accumulators":[${row("a")}],"total":1}""")

        mala.presetsJson(includeRecitations = true)

        assertEquals("true", server.takeRequest().url.queryParameter("show_recitations"))
        assertEquals(false, flags.single()!!.anonymous)
    }

    @Test
    fun `allTraditions reads the catalogue without the token`() = runTest {
        reply("""{"accumulators":[${row("a")}],"total":1}""")

        mala.presetsJson(allTraditions = true)

        assertEquals(true, flags.single()!!.anonymous)
    }

    @Test
    fun `the catalogue reads every page`() = runTest {
        val first = (1..100).joinToString(",") { row("p$it") }
        reply("""{"accumulators":[$first],"total":101,"last_used_id":"p7"}""")
        reply("""{"accumulators":[${row("p101")}],"total":101}""")

        val page = PresetsPage.fromJson(mala.presetsJson())

        assertEquals(101, page.presets.size)
        assertEquals("p7", page.lastUsedId)
        assertEquals(listOf("0", "100"), List(2) { server.takeRequest().url.queryParameter("skip") })
    }

    // The user's counts

    @Test
    fun `no accumulator yet is a null detail`() = runTest {
        reply("""{"detail":"Not found"}""", 404)

        assertNull(mala.accumulatorDetail("p1"))
        assertEquals("/api/v1/accumulators/p1", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `counts are created, sent as absolute totals and reset`() = runTest {
        reply("""{"id":"a1","parent_id":"p1","current_count":0}""", 201)
        reply("""{"id":"a1","current_count":216}""")
        reply(code = 204, body = "")
        reply(code = 201, body = "")
        reply(code = 204, body = "")

        assertEquals("a1", mala.createUserAccumulator("p1").accumulatorId)
        assertEquals(216, mala.updateUserAccumulator("a1", 216).total)
        mala.deleteUserAccumulator("a1")
        mala.submitGroupCount("ga1", 9)
        mala.deleteGroupAccumulator("ga1")

        val requests = List(5) { server.takeRequest() }
        assertEquals(
            listOf(
                "POST /api/v1/accumulators/user",
                "PUT /api/v1/accumulators/user/a1",
                "DELETE /api/v1/accumulators/user/a1",
                "POST /api/v1/group-accumulators/ga1",
                "DELETE /api/v1/group-accumulators/ga1",
            ),
            requests.map { "${it.method} ${it.url.encodedPath}" },
        )
        assertEquals("""{"parent_id":"p1"}""", requests[0].body!!.utf8())
        assertEquals("""{"current_count":216}""", requests[1].body!!.utf8())
        assertEquals("""{"current_count":9}""", requests[3].body!!.utf8())
    }

    @Test
    fun `space accumulations of a preset send membership and language`() = runTest {
        reply("""{"groups":[],"total":0}""")

        mala.accumulatorGroupsJson("p1", joinedOnly = true, language = "bo")

        val request = server.takeRequest()
        assertEquals("/api/v1/accumulators/p1/groups", request.url.encodedPath)
        assertEquals(mapOf("joined_only" to "true", "language" to "bo"), request.queries())
    }

    // Appearance

    @Test
    fun `skins parses GET mala-skins on v2`() = runTest {
        reply(
            """{"mala_skins":[{"id":"a","name":"ellipse","url":"https://s3/a.webp","default":true,"owner_space_id":null},
               {"id":"b","name":"Dark Blue","url":"https://s3/b.webp"},{"id":"c","name":"broken","url":""}]}""",
        )

        val skins = appearance.skins()

        assertEquals("/api/v2/mala-skins", server.takeRequest().url.encodedPath)
        assertEquals(listOf(MalaSkin("a", "ellipse", "https://s3/a.webp", isDefault = true), MalaSkin("b", "Dark Blue", "https://s3/b.webp")), skins)
    }

    @Test
    fun `a space's skins are asked for by owner`() = runTest {
        reply("""{"mala_skins":[]}""")

        appearance.skins(spaceId = "g1")

        assertEquals(mapOf("owner_type" to "space", "owner_id" to "g1"), server.takeRequest().queries())
    }

    @Test
    fun `deity images sort by display_order and keep the default`() = runTest {
        reply(
            """{"mantra_id":"m1","deity_images":[{"id":"second","image":{"thumbnail":"https://s3/2.jpg"},"is_default":false,"display_order":1},
               {"id":"first","image":{"thumbnail":"https://s3/1.jpg"},"is_default":true,"display_order":0},{"id":"empty","image":{}}]}""",
        )

        val images = appearance.deityImages("m1")

        assertEquals("/api/v2/mantras/m1/images", server.takeRequest().url.encodedPath)
        assertEquals(listOf("first", "second"), images.map { it.id })
        assertTrue(images.first().isDefault)
    }

    @Test
    fun `updateAppearance sends only the changed field, null included`() = runTest {
        reply("""{"mantra_id":"m1","deity_image_id":null,"mala_skin_id":"b","deity_image":{"thumbnail":"https://s3/1.jpg"},"mala_skin_url":"https://s3/b.webp"}""")

        val result = appearance.updateAppearance("m1", deityImage = AppearancePick(null))

        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/v2/users/me/mantras/m1/appearance", request.url.encodedPath)
        assertEquals("""{"deity_image_id":null}""", request.body!!.utf8())
        assertNull(result.deityImageId)
        assertEquals("b", result.malaSkinId)
        assertEquals("https://s3/b.webp", result.malaSkinUrl)
        assertEquals("https://s3/1.jpg", result.deityImage?.thumbnail)
    }

    // A space's malas and requests

    @Test
    fun `a space's mantras and the platform's ids`() = runTest {
        reply("""{"mantras":[{"id":"own"},{"id":"plat"}]}""")
        reply("""[{"id":"plat"},{"id":""}]""")

        assertEquals(listOf("own", "plat"), spaces.spaceMantras("g1").map { it.id })
        assertEquals(setOf("plat"), spaces.platformMantraIds())

        assertEquals(mapOf("owner_type" to "space", "owner_id" to "g1"), server.takeRequest().queries())
        assertEquals(emptyMap<String, String?>(), server.takeRequest().queries())
    }

    @Test
    fun `a request is sent once, never retried, and needs an id back`() = runTest {
        reply("""{"id":"r1","space_id":"g1","status":"IN_REVIEW","name":"Tara"}""", 201)

        val created = spaces.createRequest("g1", malaRequestBody(SpaceMalaDraft("Tara", "x")))

        val request = server.takeRequest()
        assertEquals("/api/v2/spaces/g1/mala-requests", request.url.encodedPath)
        assertEquals("SPACE", request.json()["audience"].toString().trim('"'))
        assertTrue(flags.single()!!.noRetry)
        assertEquals(MalaRequestStatus.IN_REVIEW, created.status)

        reply("""{"name":"Tara"}""", 201)
        assertTrue(runCatching { spaces.createRequest("g1", malaRequestBody(SpaceMalaDraft("Tara", "x"))) }.isFailure)
    }

    @Test
    fun `requests are listed by status, one page of 100`() = runTest {
        reply("""{"requests":[{"id":"r1","status":"APPROVED"}]}""")

        assertEquals(listOf(MalaRequestStatus.APPROVED), spaces.requests("g1", "APPROVED").map { it.status })
        assertEquals(mapOf("status" to "APPROVED", "skip" to "0", "limit" to "100"), server.takeRequest().queries())
    }

    @Test
    fun `an uploaded picture returns its key`() = runTest {
        reply("""{"key":"images/k.webp"}""", 201)
        reply("""{}""", 201)

        assertEquals("images/k.webp", spaces.uploadRequestImage("g1", byteArrayOf(1, 2), "bg.webp", "image/webp"))
        assertTrue(server.takeRequest().headers["Content-Type"]!!.startsWith("multipart/form-data"))
        assertTrue(runCatching { spaces.uploadRequestImage("g1", byteArrayOf(1), "bg.webp", "image/webp") }.isFailure)
    }
}
