package org.pecha.app.core.l10n

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.l10n.tolgee.TolgeeCache
import org.pecha.app.core.l10n.tolgee.TolgeeService

@OptIn(ExperimentalCoroutinesApi::class)
class L10nControllerTest {
    private class Store(var tag: String? = null) : AppLanguageStore {
        override suspend fun read() = tag

        override suspend fun write(tag: String) {
            this.tag = tag
        }
    }

    private val arbs = mapOf(
        "app_en.arb" to """{"hello":"Hello","n":"{count, plural, one {# day} other {# days}}","@n":{"placeholders":{"count":{"type":"int"}}}}""",
        "app_bo.arb" to """{"hello":"བཀྲ་ཤིས།"}""",
    )
    private val remote = mutableMapOf<String, Map<String, String>>()
    private val store = Store()

    private fun TestScope.controller(): L10nController {
        val d = UnconfinedTestDispatcher(testScheduler)
        val tolgee = TolgeeService(fetch = { remote[it] ?: emptyMap() }, cache = object : TolgeeCache {
            override fun read(language: String) = null
            override fun write(language: String, strings: Map<String, String>) = Unit
        })
        return L10nController(store, BundledStrings { arbs[it] }, tolgee, backgroundScope, d)
    }

    @Test
    fun `starts in English, then the saved language`() = runTest(UnconfinedTestDispatcher()) {
        store.tag = "bo"
        val c = controller()
        assertEquals("en", c.language.value)
        c.ensureInitialized()
        assertEquals("bo", c.language.value)
        assertEquals("བཀྲ་ཤིས།", c.strings.value.lookup.text("hello"))
        // English text for keys bo lacks, under Tibetan plural rules (no "one"), as in Flutter
        assertEquals("1 days", c.strings.value.lookup.format("n", mapOf("count" to 1)))
    }

    @Test
    fun `a saved tag this app does not offer is ignored`() = runTest(UnconfinedTestDispatcher()) {
        store.tag = "fr"
        val c = controller()
        c.ensureInitialized()
        assertEquals("en", c.language.value)
    }

    @Test
    fun `switching saves the language and serves Tolgee's strings for it only`() = runTest(UnconfinedTestDispatcher()) {
        remote["en"] = mapOf("hello" to "Hello from Tolgee")
        remote["bo-IN"] = mapOf("hello" to "Tolgee བོད")
        val c = controller()
        c.ensureInitialized()
        assertEquals("Hello from Tolgee", c.strings.value.lookup.text("hello"))
        c.setLanguage("bo")
        assertEquals("bo", store.tag)
        assertEquals("Tolgee བོད", c.strings.value.lookup.text("hello"))
    }

    @Test
    fun `an unsupported language is refused`() = runTest(UnconfinedTestDispatcher()) {
        val c = controller()
        assertTrue(runCatching { c.setLanguage("fr") }.isFailure)
        c.setLanguage("ZH_hans")
        assertEquals("zh-Hans", c.language.value)
    }
}
