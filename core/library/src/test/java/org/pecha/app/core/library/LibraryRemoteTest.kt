package org.pecha.app.core.library

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule

/**
 * Ported from Flutter `library_remote_datasource_license_test.dart`
 * (WeBuddhist-app 19a2d0e2a), plus the paths and payload shapes of the
 * other endpoints and the recording URL fallback. The base ends in `/api`,
 * as the dev library URL does.
 */
class LibraryRemoteTest {
    private val server = MockWebServer()
    private lateinit var remote: LibraryRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(ErrorInterceptor()).build()
        val api = NetworkModule.retrofit(server.url("/api").toString(), client, Json { ignoreUnknownKeys = true }).create(LibraryV2Api::class.java)
        remote = ApiLibraryRemote(api)
    }

    @After fun stop() = server.close()

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun request(): RecordedRequest = server.takeRequest()

    private fun RecordedRequest.all(name: String): List<String?> = url.queryParameterValues(name)

    private fun page(vararg items: String) = """{"items":[${items.joinToString(",")}],"has_more":false,"offset":0,"limit":20}"""

    // Ported: licenses

    @Test
    fun `only cc0 and public texts are allowed`() {
        assertEquals(listOf("cc0", "public"), LibraryLicense.allowed)
    }

    @Test
    fun `text listing asks for allowed licenses as repeated keys`() = runTest {
        reply(page("""{"id":"t1","title":{"en":"T"},"language":"en"}"""))

        val result = remote.fetchTexts(tagGroups = listOf("TAG", "TI,PA"), language = "en")

        val sent = request()
        assertEquals("/api/v2/texts", sent.url.encodedPath)
        assertEquals(listOf("cc0", "public"), sent.all("license"))
        // The tag filter is unchanged alongside it.
        assertEquals(listOf("TAG", "TI,PA"), sent.all("tag_id"))
        assertEquals("en", sent.url.queryParameter("language"))
        assertNull(sent.url.queryParameter("title"))
        assertEquals("t1", result.items.single().id)
    }

    @Test
    fun `related segments ask for allowed licenses as repeated keys`() = runTest {
        reply(page("""{"id":"r1","reference":"1","lines":[],"text_id":"t2","edition_id":"e2"}"""))

        val page = remote.fetchRelatedSegments("s1", limit = 20, offset = 40)

        val sent = request()
        assertEquals("/api/v2/segments/s1/related", sent.url.encodedPath)
        assertEquals(listOf("cc0", "public"), sent.all("license"))
        assertEquals("20", sent.url.queryParameter("limit"))
        assertEquals("40", sent.url.queryParameter("offset"))
        assertEquals("r1", page.items.single().id)
    }

    // Paths and payloads

    @Test
    fun `an empty language or title is left out`() = runTest {
        reply(page())

        remote.fetchTexts(tagGroups = emptyList(), language = "", title = "")

        val sent = request()
        assertNull(sent.url.queryParameter("language"))
        assertNull(sent.url.queryParameter("title"))
        assertEquals(emptyList<String>(), sent.all("tag_id"))
    }

    @Test
    fun `edition content is a bare string, cut by span`() = runTest {
        reply("\"ཀ་ཁ་ག\"")

        val content = remote.fetchEditionContent("e1", spanStart = 3, spanEnd = 9)

        val sent = request()
        assertEquals("/api/v2/editions/e1/content", sent.url.encodedPath)
        assertEquals("3", sent.url.queryParameter("span_start"))
        assertEquals("9", sent.url.queryParameter("span_end"))
        assertEquals("ཀ་ཁ་ག", content)
    }

    @Test
    fun `segment content also reads a content object`() = runTest {
        reply("""{"content":"line"}""")

        assertEquals("line", remote.fetchSegmentContent("s1"))
        assertEquals("/api/v2/segments/s1/content", request().url.encodedPath)
    }

    @Test
    fun `content of another shape fails`() = runTest {
        reply("[]")

        try {
            remote.fetchEditionContent("e1", 0, 1)
            fail("expected a failure")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("/v2/editions/{id}/content"))
        }
    }

    @Test
    fun `lists are read from bare arrays`() = runTest {
        reply("""[{"id":"toc","edition_id":"e1","text_id":"t1","sections":[{"id":"h","title":{"en":"H"},"span":{"start":0,"end":5}}]}]""")
        reply("""[{"span":{"start":1,"end":2},"id":"y","edition_id":"e1","text_id":"t1"}]""")
        reply("""[{"code":"bo","name":"Tibetan"},"junk"]""")

        assertEquals("h", remote.fetchTableOfContents("e1").single().sections.single().id)
        assertEquals(LibraryLineSpan(1, 2), remote.fetchYigchungs("e1").single().span)
        assertEquals(listOf(LibraryLanguage("bo", "Tibetan")), remote.fetchLanguages())
        assertEquals(
            listOf("/api/v2/editions/e1/table-of-contents", "/api/v2/editions/e1/yigchungs", "/api/v2/languages"),
            List(3) { request().url.encodedPath },
        )
    }

    @Test
    fun `segments and alignments are paged`() = runTest {
        reply(page("""{"id":"s1","lines":[{"start":0,"end":4}]}"""))
        reply(page("""{"source_segment":{"id":"a"},"target_segment":{"id":"b"}}"""))

        assertEquals("s1", remote.fetchEditionSegments("e1", limit = 500, offset = 500).items.single().id)
        assertEquals("b", remote.fetchAlignments("e1", "e2").items.single().target.id)

        val segments = request()
        assertEquals("/api/v2/editions/e1/segmentation/segments", segments.url.encodedPath)
        assertEquals("500", segments.url.queryParameter("offset"))
        val alignments = request()
        assertEquals("/api/v2/editions/e1/alignments/e2", alignments.url.encodedPath)
        assertEquals("500", alignments.url.queryParameter("limit"))
    }

    @Test
    fun `search sends its filters and type`() = runTest {
        reply("""[{"text_id":"t","edition_id":"e","segment_ids":["s"],"context":"c","score":0.5}]""")

        val hits = remote.searchContent("ཀ", editionId = "e")

        val sent = request()
        assertEquals("/api/v2/content-search", sent.url.encodedPath)
        assertEquals("ཀ", sent.url.queryParameter("query"))
        assertEquals("exact", sent.url.queryParameter("search_type"))
        assertEquals("50", sent.url.queryParameter("limit"))
        assertEquals("e", sent.url.queryParameter("edition_id"))
        assertNull(sent.url.queryParameter("text_id"))
        assertEquals(0.5, hits.single().score, 0.0)
    }

    @Test
    fun `a missing text is a NotFoundException`() = runTest {
        reply("""{"detail":"missing"}""", code = 404)

        try {
            remote.fetchText("t1")
            fail("expected a failure")
        } catch (_: NotFoundException) {
        }
    }

    // Recording URL

    @Test
    fun `the recording url comes from content url`() = runTest {
        reply("""{"url":"https://s3/a.mp3","expires_at":"2026-12-17T10:00:00Z"}""")

        val url = remote.fetchRecordingAudioUrl("r1")

        assertEquals("https://s3/a.mp3", url.url)
        assertEquals("/api/v2/recordings/r1/content/url", request().url.encodedPath)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `audio-url is the fallback when content url is not found`() = runTest {
        reply("""{"detail":"Not Found"}""", code = 404)
        reply("""{"url":"https://s3/b.mp3","expires_in":900}""")

        val url = remote.fetchRecordingAudioUrl("r1")

        assertEquals("https://s3/b.mp3", url.url)
        assertEquals(900, url.expiresIn)
        assertEquals("/api/v2/recordings/r1/content/url", request().url.encodedPath)
        assertEquals("/api/v2/recordings/r1/audio-url", request().url.encodedPath)
    }

    @Test
    fun `when both recording paths are missing the first 404 is thrown`() = runTest {
        reply("""{"detail":"Recording not found"}""", code = 404)
        reply("""{"detail":"Not Found"}""", code = 404)

        try {
            remote.fetchRecordingAudioUrl("r1")
            fail("expected a failure")
        } catch (e: NotFoundException) {
            assertEquals("Recording not found", e.message)
        }
    }

    @Test
    fun `a server error on content url is not retried on audio-url`() = runTest {
        reply("""{"detail":"boom"}""", code = 500)

        try {
            remote.fetchRecordingAudioUrl("r1")
            fail("expected a failure")
        } catch (_: ServerException) {
        }
        assertEquals(1, server.requestCount)
    }
}
