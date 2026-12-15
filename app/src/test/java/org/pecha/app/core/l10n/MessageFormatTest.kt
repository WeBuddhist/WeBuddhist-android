package org.pecha.app.core.l10n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFormatTest {
    private fun f(message: String, vararg args: Pair<String, Any>, language: String = "en") =
        MessageFormat.format(message, mapOf(*args), language)

    private val rounds = "{count, plural,\n=0 {0 rounds}\n=1 {1 round}\nother {{count} rounds}\n}"

    @Test
    fun `plain text and placeholders`() {
        assertEquals("Hello", f("Hello"))
        assertEquals("My total: 108", f("My total: {count}", "count" to "108"))
        assertEquals("a 1 b two", f("a {x} b {y}", "x" to 1, "y" to "two"))
    }

    @Test
    fun `an apostrophe is a plain character, as in Flutter's gen-l10n`() {
        assertEquals("You're all set, Tashi's", f("You're all set, {name}'s", "name" to "Tashi"))
        assertEquals("'{x}' stays", f("'{x}' stays", "x" to "{x}"))
    }

    @Test
    fun `exact branches come before plural categories`() {
        assertEquals("0 rounds", f(rounds, "count" to 0))
        assertEquals("1 round", f(rounds, "count" to 1))
        assertEquals("5 rounds", f(rounds, "count" to 5))
    }

    @Test
    fun `hash prints the plural number, outside a plural it is text`() {
        assertEquals("5 beads", f("{n, plural, one {# bead} other {# beads}}", "n" to 5))
        assertEquals("1 bead", f("{n, plural, one {# bead} other {# beads}}", "n" to 1))
        assertEquals("#1 of {total}".replace("{total}", "3"), f("#1 of {total}", "total" to 3))
    }

    @Test
    fun `plural rules per language`() {
        val m = "{n, plural, one {one} other {other}}"
        assertEquals("other", f(m, "n" to 0, language = "en"))
        assertEquals("one", f(m, "n" to 1, language = "it"))
        assertEquals("one", f(m, "n" to 0, language = "hi"))
        assertEquals("one", f(m, "n" to 0, language = "si"))
        assertEquals("other", f(m, "n" to 0, language = "mr"))
        assertEquals("one", f(m, "n" to 1, language = "ne"))
        assertEquals("one", f(m, "n" to 1, language = "mn"))
        listOf("bo", "zh", "zh-Hans", "th", "my", "vi").forEach {
            assertEquals(it, "other", f(m, "n" to 1, language = it))
        }
    }

    @Test
    fun `select and nested placeholders`() {
        val m = "{kind, select, group {In {name}} other {Alone}}"
        assertEquals("In Sangha", f(m, "kind" to "group", "name" to "Sangha"))
        assertEquals("Alone", f(m, "kind" to "x", "name" to "Sangha"))
    }

    @Test
    fun `space before a closing brace and newlines between branches are fine`() {
        assertEquals("2 x", f("{n, plural,\n  one {# x}\n  other {# x} }", "n" to 2))
    }

    @Test
    fun `malformed messages and missing values throw`() {
        listOf("{n, plural, one {a}}", "{n, plural, other {a}", "a }", "{ }", "{n, number}").forEach {
            assertFalse(it, MessageFormat.parses(it))
        }
        assertTrue(runCatching { f("{x}") }.exceptionOrNull() is MessageFormatException)
    }

    @Test
    fun `argument names include branch placeholders`() {
        assertEquals(setOf("count"), MessageFormat.argumentNames(rounds))
        assertEquals(setOf("kind", "name"), MessageFormat.argumentNames("{kind, select, a {{name}} other {x}}"))
    }
}
