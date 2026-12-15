package org.pecha.app.core.l10n

import org.junit.Assert.assertEquals
import org.junit.Test

/** Ported from Flutter test/core/l10n/tolgee_bridge_test.dart, plus the bundled fallback chain. */
class StringTableTest {
    private val en = mapOf("hello" to "Hello", "greet" to "Hi {name}", "only_en" to "English only")
    private val zh = mapOf("hello" to "你好", "greet" to "嗨 {name}")
    private val zhHans = mapOf("greet" to "嗨 {name}!")

    @Test
    fun `bundled values fall through the language, then zh for zh-Hans, then en`() {
        val t = StringTable("zh-Hans", listOf(zhHans, zh, en))
        assertEquals("嗨 Tashi!", t.format("greet", mapOf("name" to "Tashi")))
        assertEquals("你好", t.text("hello"))
        assertEquals("English only", t.text("only_en"))
        assertEquals("missing_key", t.text("missing_key"))
    }

    @Test
    fun `serves a loaded string over the bundled one`() {
        val t = StringTable("en", listOf(en), mapOf("hello" to "Hello from Tolgee"))
        assertEquals("Hello from Tolgee", t.text("hello"))
    }

    @Test
    fun `a missing or blank remote key falls back`() {
        val t = StringTable("en", listOf(en), mapOf("hello" to ""))
        assertEquals("Hello", t.text("hello"))
        assertEquals("English only", t.text("only_en"))
    }

    @Test
    fun `a placeholder string formats from the payload`() {
        val t = StringTable("en", listOf(en), mapOf("greet" to "Welcome {name}"))
        assertEquals("Welcome Tashi", t.format("greet", mapOf("name" to "Tashi")))
    }

    @Test
    fun `Tibetan placeholder and plural strings format over the air`() {
        val t = StringTable("bo", listOf(en), mapOf("n" to "{count, plural, other {ཐེངས་ {count}}}"))
        assertEquals("ཐེངས་ 3", t.format("n", mapOf("count" to 3)))
    }

    @Test
    fun `whitespace before a closing brace is tolerated`() {
        val t = StringTable("en", listOf(en), mapOf("n" to "{count, plural, one {# item} other {# items} }"))
        assertEquals("2 items", t.format("n", mapOf("count" to 2)))
    }

    @Test
    fun `a malformed remote message, or one without placeholders, falls back`() {
        assertEquals("Hi Tashi", StringTable("en", listOf(en), mapOf("greet" to "Hi {name")).format("greet", mapOf("name" to "Tashi")))
        assertEquals("Hi Tashi", StringTable("en", listOf(en), mapOf("greet" to "Hi")).format("greet", mapOf("name" to "Tashi")))
    }
}
