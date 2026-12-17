package org.pecha.app.core.reader

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `reader_settings_sync_wire_test.dart` and `reader_text_size_provider_test.dart`, plus the sync plan's rules. */
class ReaderSyncWireTest {
    // ---- ReaderAppearance wire shape ----

    @Test
    fun `defaults send nothing`() {
        assertEquals(JsonObject(emptyMap()), ReaderAppearance().toWire())
    }

    @Test
    fun `round trips what was changed`() {
        val prefs = ReaderAppearance(background = "sky", originalStep = 5, translationStep = 2, spacing = ReaderSpacing.RELAXED, verseNumbers = false)

        assertEquals(
            obj("background" to "sky", "original_step" to 5, "translation_step" to 2, "spacing" to "relaxed", "verse_numbers" to false),
            prefs.toWire(),
        )
        assertEquals(prefs, ReaderAppearance.fromWire(prefs.toWire()))
    }

    @Test
    fun `values it does not recognise read as defaults`() {
        val prefs = ReaderAppearance.fromWire(
            obj("background" to "neon", "original_step" to "big", "translation_step" to 99, "spacing" to "huge", "fonts" to "none", "verse_numbers" to "no"),
        )

        assertEquals(ReaderBackgrounds.DEFAULT, prefs.background)
        assertEquals(ReaderTextSteps.DEFAULT, prefs.originalStep)
        assertEquals(ReaderTextSteps.MAX, prefs.translationStep)
        assertEquals(ReaderSpacing.NORMAL, prefs.spacing)
        assertEquals(emptyMap<String, Map<String, String>>(), prefs.fonts)
        assertTrue(prefs.verseNumbers)
    }

    @Test
    fun `font picks round trip, unreadable lines and ids dropped`() {
        val wire = obj("fonts" to obj("original" to obj("tibetan" to "jomolhari", "pali" to 3), "margin" to obj("tibetan" to "x")))

        val prefs = ReaderAppearance.fromWire(wire)

        assertEquals(mapOf("original" to mapOf("tibetan" to "jomolhari")), prefs.fonts)
        assertEquals(obj("fonts" to obj("original" to obj("tibetan" to "jomolhari"))), prefs.toWire())
        assertEquals(prefs.fonts, ReaderAppearance.decodeFonts(ReaderAppearance.encodeFonts(prefs.fonts)))
        assertEquals(emptyMap<String, Map<String, String>>(), ReaderAppearance.decodeFonts("{oops"))
    }

    @Test
    fun `an old font size becomes the nearest step`() {
        val expected = mapOf(18.0 to 3, 12.0 to 1, 14.0 to 1, 22.0 to 4, 28.0 to 6, 36.0 to 7, 44.0 to 7)
        for ((size, step) in expected) assertEquals("font size $size", step, ReaderTextSteps.forLegacyFontSize(size))
    }

    // ---- ReaderSyncBlocks ----

    @Test
    fun `key order does not count as a change`() {
        val a = ReaderSyncBlocks(appearance = obj("spacing" to "relaxed", "x" to 1))
        val b = ReaderSyncBlocks(appearance = obj("x" to 1, "spacing" to "relaxed"))

        assertTrue(a.sameBlock(ReaderSyncBlock.APPEARANCE, b))
    }

    @Test
    fun `a corrupt stored value reads as nothing synced`() {
        assertNull(ReaderSyncBlocks.decode("{oops"))
        assertNull(ReaderSyncBlocks.decode("[]"))
        assertNull(ReaderSyncBlocks.decode(null))
    }

    @Test
    fun `round trips through storage`() {
        val blocks = ReaderSyncBlocks(appearance = obj("background" to "sky"), chant = obj("scripts" to obj("bo" to null)), listLanguage = "hi")

        val decoded = ReaderSyncBlocks.decode(blocks.encode())!!

        for (block in ReaderSyncBlock.entries) assertTrue(block.name, decoded.sameBlock(block, blocks))
    }

    @Test
    fun `marks the chant picks with their language, an empty block not`() {
        val picks = ReaderSyncBlocks(chant = obj("translation_on" to true))

        val marked = picks.withChantLanguage("bo")

        assertEquals(obj("translation_on" to true, "language" to "bo"), marked.chant)
        assertEquals("bo", marked.chantLanguage)
        assertEquals(obj("translation_on" to true), marked.chantPicks)
        assertNull(picks.chantLanguage)
        assertTrue(ReaderSyncBlocks().withChantLanguage("bo").chant.isEmpty())
    }

    @Test
    fun `reads the chant language out of a server reader object`() {
        assertEquals("bo", ReaderSyncBlocks.chantLanguageOfReader(obj("chant" to obj("language" to "bo"))))
        assertNull(ReaderSyncBlocks.chantLanguageOfReader(obj("chant" to obj())))
        assertNull(ReaderSyncBlocks.chantLanguageOfReader(obj()))
    }

    @Test
    fun `a newer schema is told apart from this one`() {
        assertTrue(ReaderSyncBlocks.isNewerSchema(obj("schema_version" to 2)))
        assertTrue(!ReaderSyncBlocks.isNewerSchema(obj("schema_version" to 1)))
        assertTrue(!ReaderSyncBlocks.isNewerSchema(obj("schema_version" to "9")))
        assertTrue(!ReaderSyncBlocks.isNewerSchema(obj()))
    }

    // ---- planReaderSettingsSync ----

    private val sky = ReaderSyncBlocks(appearance = obj("background" to "sky"))
    private val gold = ReaderSyncBlocks(appearance = obj("background" to "gold"))

    private fun plan(owner: String?, synced: ReaderSyncBlocks?, local: ReaderSyncBlocks, serverHasSettings: Boolean = true, languageMatches: Boolean = true) =
        planReaderSettingsSync("user-a", owner, synced, local, server = sky, serverHasSettings = serverHasSettings, languageMatches = languageMatches)

    @Test
    fun `the same account uploads only what changed since the last sync`() {
        val result = plan(owner = "user-a", synced = sky, local = gold)

        assertEquals(setOf(ReaderSyncBlock.APPEARANCE), result.upload)
        assertEquals(setOf(ReaderSyncBlock.CHANT, ReaderSyncBlock.LIST_LANGUAGE), result.apply)
    }

    @Test
    fun `a device never synced takes the account's settings, or gives its own to an empty account`() {
        assertEquals(ReaderSyncBlock.entries.toSet(), plan(owner = null, synced = null, local = gold).apply)
        assertEquals(ReaderSyncBlock.entries.toSet(), plan(owner = null, synced = null, local = gold, serverHasSettings = false).upload)
    }

    @Test
    fun `another account's device takes everything from the server, its notes ignored`() {
        val result = plan(owner = "user-b", synced = sky, local = gold, serverHasSettings = false)

        assertEquals(ReaderSyncBlock.entries.toSet(), result.apply)
        assertTrue(result.upload.isEmpty())
    }

    @Test
    fun `chant picks of another language are left alone, or cleared for another account`() {
        val same = plan(owner = "user-a", synced = sky, local = sky, languageMatches = false)
        assertTrue(ReaderSyncBlock.CHANT !in same.apply && ReaderSyncBlock.CHANT !in same.upload)

        val foreign = plan(owner = "user-b", synced = null, local = sky, languageMatches = false)
        assertTrue(ReaderSyncBlock.CHANT in foreign.apply)
        assertTrue(foreign.target.chant.isEmpty())
    }
}
