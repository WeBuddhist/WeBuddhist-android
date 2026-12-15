package org.pecha.app.core.l10n.tolgee

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/core/l10n/tolgee_service_test, tolgee_cdn_test and tolgee_locale_map_test. */
class TolgeeTest {
    private class MemoryCache : TolgeeCache {
        val saved = mutableMapOf<String, Map<String, String>>()

        override fun read(language: String) = saved[language]

        override fun write(language: String, strings: Map<String, String>) {
            saved[language] = strings
        }
    }

    private val cache = MemoryCache()
    private var now = 0L
    private val fetches = mutableListOf<String>()
    private val answers = ArrayDeque<Any>()

    private fun service() = TolgeeService(
        fetch = { tag ->
            fetches += tag
            when (val a = answers.removeFirstOrNull() ?: emptyMap<String, String>()) {
                is CompletableDeferred<*> -> @Suppress("UNCHECKED_CAST") (a as CompletableDeferred<Map<String, String>>).await()
                is Exception -> throw a
                else -> @Suppress("UNCHECKED_CAST") (a as Map<String, String>)
            }
        },
        cache = cache,
        clock = { now },
    )

    // ---- service

    @Test
    fun `a language load serves its strings`() = runTest {
        val s = service()
        answers += mapOf("hello" to "སྐུ་གཟུགས་བཟང་།")
        assertTrue(s.setLanguage("bo"))
        assertEquals(listOf("bo-IN"), fetches)
        assertEquals(TolgeePayload("bo", mapOf("hello" to "སྐུ་གཟུགས་བཟང་།"), fetched = true), s.payload.value)
    }

    @Test
    fun `refresh is throttled, then picks up an edit`() = runTest {
        val s = service()
        answers += mapOf("a" to "1")
        s.setLanguage("en")
        now += 60_000
        assertFalse(s.refresh())
        now += 5 * 60_000
        answers += mapOf("a" to "2")
        assertTrue(s.refresh())
        assertEquals("2", s.payload.value!!.strings["a"])
    }

    @Test
    fun `refresh without edits reports no change`() = runTest {
        val s = service()
        answers += mapOf("a" to "1")
        s.setLanguage("en")
        now += 10 * 60_000
        answers += mapOf("a" to "1")
        assertFalse(s.refresh())
    }

    @Test
    fun `keeps the loaded strings after a failure or an empty payload`() = runTest {
        val s = service()
        answers += mapOf("a" to "1")
        s.setLanguage("en")
        now += 10 * 60_000
        answers += IllegalStateException("offline")
        assertFalse(s.refresh())
        now += 10 * 60_000
        answers += emptyMap<String, String>()
        assertFalse(s.refresh())
        assertEquals("1", s.payload.value!!.strings["a"])
    }

    @Test
    fun `refresh before any language was requested does nothing`() = runTest {
        assertFalse(service().refresh())
        assertTrue(fetches.isEmpty())
    }

    @Test
    fun `a failed first load is retried on a later refresh`() = runTest {
        val s = service()
        answers += emptyMap<String, String>()
        assertFalse(s.setLanguage("en"))
        now += 10 * 60_000
        answers += mapOf("a" to "1")
        assertTrue(s.refresh())
        assertEquals("1", s.payload.value!!.strings["a"])
    }

    @Test
    fun `a language change during a fetch wins`() = runTest {
        val s = service()
        val slow = CompletableDeferred<Map<String, String>>()
        answers += slow
        val first = async { s.setLanguage("en") }
        yield()
        answers += mapOf("a" to "བོད")
        val second = async { s.setLanguage("bo") }
        slow.complete(mapOf("a" to "English"))
        first.await()
        second.await()
        assertEquals("bo", s.payload.value!!.language)
        assertEquals("བོད", s.payload.value!!.strings["a"])
    }

    @Test
    fun `a switch never shows the previous language's strings`() = runTest {
        val s = service()
        answers += mapOf("a" to "English")
        s.setLanguage("en")
        val slow = CompletableDeferred<Map<String, String>>()
        answers += slow
        val switch = async { s.setLanguage("bo") }
        yield()
        assertNull(s.payload.value) // nothing saved for bo yet: bundled strings meanwhile
        slow.complete(mapOf("a" to "བོད"))
        switch.await()
    }

    @Test
    fun `the saved copy shows at once and is replaced by the fetched one`() = runTest {
        cache.saved["bo"] = mapOf("a" to "old")
        val s = service()
        s.showSaved("bo")
        assertEquals(TolgeePayload("bo", mapOf("a" to "old"), fetched = false), s.payload.value)
        answers += mapOf("a" to "new")
        s.setLanguage("bo")
        assertEquals(TolgeePayload("bo", mapOf("a" to "new"), fetched = true), s.payload.value)
        assertEquals(mapOf("a" to "new"), cache.saved["bo"])
    }

    @Test
    fun `offline with a saved copy keeps the saved copy`() = runTest {
        cache.saved["en"] = mapOf("a" to "saved")
        val s = service()
        answers += IllegalStateException("offline")
        assertFalse(s.setLanguage("en"))
        assertEquals("saved", s.payload.value!!.strings["a"])
    }

    @Test
    fun `the file cache round-trips and ignores junk`() {
        val dir = Files.createTempDirectory("tolgee").toFile()
        val c = FileTolgeeCache(dir)
        c.write("zh-Hans", mapOf("a" to "你好", "b" to "\"quoted\""))
        assertEquals(mapOf("a" to "你好", "b" to "\"quoted\""), c.read("zh-Hans"))
        File(dir, "bo.json").writeText("not json")
        assertNull(c.read("bo"))
        assertNull(c.read("en"))
    }

    // ---- CDN

    private fun cdn(server: MockWebServer, base: String = server.url("/p/webuddhist").toString()) = TolgeeCdn(OkHttpClient(), base)

    @Test
    fun `fetch requests base-slash-tag-dot-json and parses a flat payload`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"a":"ཀ","n":1,"o":{"x":"y"}}""").build())
            val strings = cdn(server, server.url("/p/webuddhist/").toString()).fetch("bo-IN")
            assertEquals("/p/webuddhist/bo-IN.json", server.takeRequest().target)
            assertEquals(mapOf("a" to "ཀ"), strings)
        }
    }

    @Test
    fun `a 404, a non-object body or a dead server yields nothing`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(404).build())
            server.enqueue(MockResponse.Builder().body("[1,2]").build())
            assertEquals(emptyMap<String, String>(), cdn(server).fetch("en"))
            assertEquals(emptyMap<String, String>(), cdn(server).fetch("en"))
        }
        assertEquals(emptyMap<String, String>(), TolgeeCdn(OkHttpClient(), "http://127.0.0.1:1/x").fetch("en"))
    }

    // ---- tags

    @Test
    fun `cdn tags`() {
        assertEquals("bo-IN", TolgeeLocaleMap.cdnTagFor("bo"))
        assertEquals("zh-Hant-TW", TolgeeLocaleMap.cdnTagFor("zh"))
        assertEquals("zh-Hans-CN", TolgeeLocaleMap.cdnTagFor("zh-Hans"))
        assertEquals("vi-VN", TolgeeLocaleMap.cdnTagFor("vi"))
        listOf("en", "hi", "mn", "ne", "th", "my", "mr", "si", "it").forEach { assertEquals(it, TolgeeLocaleMap.cdnTagFor(it)) }
    }

    @Test
    fun `app languages from tags keep the two Chinese scripts apart`() {
        assertEquals("bo", TolgeeLocaleMap.appLanguageOf("bo-IN"))
        assertEquals("zh", TolgeeLocaleMap.appLanguageOf("zh-Hant-TW"))
        assertEquals("zh-Hans", TolgeeLocaleMap.appLanguageOf("zh_Hans"))
        assertEquals("zh-Hans", TolgeeLocaleMap.appLanguageOf("zh-Hans-CN"))
        assertEquals("vi", TolgeeLocaleMap.appLanguageOf("vi-VN"))
    }
}
