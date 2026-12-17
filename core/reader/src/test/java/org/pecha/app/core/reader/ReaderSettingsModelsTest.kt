package org.pecha.app.core.reader

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ported from Flutter (WeBuddhist-app 19a2d0e2a)
 * `test/features/reader/data/models/reader_language_option_json_test.dart`,
 * the model group of `test/features/reader/reader_context_layout_prefs_test.dart`
 * and the model, pick and audience groups of
 * `test/features/reader/transliteration/stored_transliteration_test.dart`,
 * plus the slot config's stored form and the server shape of the picks.
 */
class ReaderSettingsModelsTest {
    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    // ReaderLanguageOption (screen cache round trip)

    private fun ReaderLanguageOption.roundTrip() = ReaderLanguageOption.fromJson(obj(toJson().toString()))

    @Test
    fun `a root-only language keeps zero translations`() {
        assertEquals(0, ReaderLanguageOption("bo", "Tibetan", versionCount = 1, translationCount = 0).roundTrip().translationCount)
    }

    @Test
    fun `a server row without the count falls back to its versions`() {
        assertEquals(3, ReaderLanguageOption.fromJson(obj("""{"language_code":"en","language":"English","version_count":3}""")).translationCount)
    }

    // ReaderContextLayoutPrefs

    private val empty = ReaderContextLayoutPrefs.EMPTY

    @Test
    fun `starts with no picks`() {
        assertNull(empty.originalVisible)
        assertNull(empty.translationOn)
        assertNull(empty.translationLanguage)
        assertFalse(empty.hasScriptFor("bo"))
    }

    @Test
    fun `a deliberate as-written is a pick, unlike no pick`() {
        val prefs = empty.withScript("bo", null)

        assertNotEquals(empty, prefs)
        assertTrue(prefs.hasScriptFor("bo"))
        assertNull(prefs.scriptFor("bo"))
        assertFalse(prefs.hasScriptFor("pi"))
    }

    @Test
    fun `copy keeps the other fields`() {
        val prefs = empty.copy(originalVisible = false).copy(translationOn = true).copy(translationLanguage = "hi").withScript("bo", "phonetic:hi")

        assertEquals(false, prefs.originalVisible)
        assertEquals(true, prefs.translationOn)
        assertEquals("hi", prefs.translationLanguage)
        assertEquals("phonetic:hi", prefs.scriptFor("bo"))
    }

    @Test
    fun `round-trips through JSON, nulls included`() {
        val prefs = empty.copy(originalVisible = false).withScript("bo", "phonetic").withScript("pi", null)

        val decoded = ReaderContextLayoutPrefs.decode(prefs.encode())

        assertEquals(prefs, decoded)
        assertTrue(decoded.hasScriptFor("pi"))
        assertNull(decoded.scriptFor("pi"))
        assertNull(decoded.translationOn)
    }

    @Test
    fun `a translation edition is kept per text, the latest pick winning`() {
        val prefs = empty.withTranslationVersion("text-1", "v-en").withTranslationVersion("text-2", "v-hi").withTranslationVersion("text-1", "v-en-2")

        assertEquals("v-en-2", prefs.translationVersionFor("text-1"))
        assertEquals("v-hi", prefs.translationVersionFor("text-2"))
        assertNull(prefs.translationVersionFor("text-3"))
        // The newest pick is last.
        assertEquals(listOf("text-2", "text-1"), prefs.translationVersions.keys.toList())
    }

    @Test
    fun `forgets the oldest text past the cap`() {
        val cap = ReaderContextLayoutPrefs.MAX_TRANSLATION_VERSIONS
        var prefs = empty
        for (i in 0..cap) prefs = prefs.withTranslationVersion("text-$i", "v-$i")

        assertEquals(cap, prefs.translationVersions.size)
        assertNull(prefs.translationVersionFor("text-0"))
        assertEquals("v-1", prefs.translationVersionFor("text-1"))
        assertEquals("v-$cap", prefs.translationVersionFor("text-$cap"))
    }

    @Test
    fun `translation editions round-trip in order, bad entries dropped`() {
        val prefs = empty.withTranslationVersion("text-2", "v-hi").withTranslationVersion("text-1", "v-en")

        val decoded = ReaderContextLayoutPrefs.decode(prefs.encode())

        assertEquals(prefs, decoded)
        assertEquals(listOf("text-2", "text-1"), decoded.translationVersions.keys.toList())
        assertEquals(mapOf("text-3" to "v"), ReaderContextLayoutPrefs.fromJson(obj("""{"translationVersions":{"text-1":3,"text-2":null,"text-3":"v"}}""")).translationVersions)
        assertTrue(ReaderContextLayoutPrefs.fromJson(obj("""{"translationVersions":"v"}""")).translationVersions.isEmpty())
    }

    @Test
    fun `a corrupt or foreign value reads as no picks`() {
        assertEquals(empty, ReaderContextLayoutPrefs.decode("not json"))
        assertEquals(empty, ReaderContextLayoutPrefs.decode("[]"))
        val odd = ReaderContextLayoutPrefs.fromJson(obj("""{"originalVisible":"yes","scripts":{"bo":3,"pi":"si"}}"""))
        assertNull(odd.originalVisible)
        assertFalse(odd.hasScriptFor("bo"))
        assertEquals("si", odd.scriptFor("pi"))
    }

    @Test
    fun `the server shape leaves out what was never picked but keeps as-written`() {
        val prefs = empty.copy(translationOn = true).withScript("bo", null).withTranslationVersion("t", "v")

        val wire = prefs.toWire()

        assertEquals(obj("""{"translation_on":true,"scripts":{"bo":null},"translation_versions":{"t":"v"}}"""), wire)
        assertEquals(prefs, ReaderContextLayoutPrefs.fromWire(wire))
        assertEquals(JsonObject(emptyMap()), empty.toWire())
    }

    // ReaderSlotConfig and ReaderDualLayoutSettings

    @Test
    fun `slots are equal by what they show, not their labels`() {
        val slot = ReaderSlotConfig("bo", "Tibetan", versionId = "E1", versionLabel = "Root")

        assertEquals(slot, slot.copy(languageLabel = "བོད་ཡིག", versionLabel = "Other label"))
        assertNotEquals(slot, slot.copy(versionId = "E2"))
        assertTrue(ReaderSlotConfig.EMPTY.isUnset)
    }

    @Test
    fun `the dual layout survives its stored form, and a corrupt one reads as the first layout`() {
        val layout = ReaderDualLayoutSettings(
            secondaryEnabled = true,
            originalVisible = false,
            originalScriptId = "phonetic",
            primary = ReaderSlotConfig("bo", "Tibetan", versionId = "E1"),
            secondary = ReaderSlotConfig("en", "English", versionId = "E2", versionUnavailable = false),
        )

        assertEquals(layout, ReaderDualLayoutSettings.decode(layout.encode()))
        assertEquals(ReaderDualLayoutSettings.INITIAL, ReaderDualLayoutSettings.decode("{oops"))
        // A slot stored without its language reads as English.
        assertEquals("en", ReaderDualLayoutSettings.decode("""{"primary":{}}""").primary.languageCode)
    }

    // StoredTransliteration

    private fun stored(id: String, audience: String, script: String = "Latn", source: String? = "https://kagyumonlam.org", stale: Boolean = false) =
        StoredTransliteration(editionId = id, script = script, audience = audience, source = source, stale = stale)

    @Test
    fun `a language name and its code are the same audience`() {
        // The dev library says `english`; the issue's examples say `en`.
        assertEquals("en", normalizeAudience("english"))
        assertEquals("fr", normalizeAudience(" French "))
        assertEquals("en", normalizeAudience("EN"))
        assertEquals("es", normalizeAudience("es"))
    }

    @Test
    fun `a tag keeps its main part`() {
        assertEquals("zh", normalizeAudience("zh-Hant"))
        assertEquals("pt", normalizeAudience("pt_BR"))
    }

    @Test
    fun `a value that names no known language is kept, in lower case`() {
        assertEquals("klingon", normalizeAudience("Klingon"))
        assertEquals("old-norse", normalizeAudience("old-norse"))
    }

    @Test
    fun `nothing given is no audience`() {
        assertEquals("", normalizeAudience(null))
        assertEquals("", normalizeAudience("  "))
    }

    @Test
    fun `reads the library's values`() {
        val transliteration = StoredTransliteration.fromLibrary("ED7", script = "Latn", phoneticsFor = "english", source = " https://kagyumonlam.org ", stale = true)

        assertEquals("en", transliteration.audience)
        assertEquals("https://kagyumonlam.org", transliteration.source)
        assertTrue(transliteration.stale)
        assertTrue(transliteration.isLatin)
    }

    @Test
    fun `its font follows its script, not the text's language`() {
        assertEquals("en", stored("a", "en").fontLanguage)
        assertEquals("en", stored("a", "fr").fontLanguage)
        assertEquals("zh", stored("a", "zh", script = "Hant").fontLanguage)
        assertEquals("mn", stored("a", "ru", script = "Cyrl").fontLanguage)
    }

    @Test
    fun `survives a round trip through json`() {
        val transliteration = stored("ED7", "en", stale = true)

        assertEquals(transliteration, StoredTransliteration.fromJson(obj(transliteration.toJson().toString())))
    }

    @Test
    fun `names the audience, script and source, not the edition`() {
        val pick = stored("ED7", "en").pickId

        assertEquals("library:en:Latn:https://kagyumonlam.org", pick)
        // The same publisher's English on another text is the same pick.
        assertEquals(pick, stored("OTHER", "en").pickId)
    }

    @Test
    fun `parses back, colons of the source included`() {
        val pick = StoredTransliterationPick.parse("library:en:Latn:https://kagyumonlam.org")!!

        assertEquals("en", pick.audience)
        assertEquals("Latn", pick.script)
        assertEquals("https://kagyumonlam.org", pick.source)
        assertNull(StoredTransliterationPick.parse("library:zh:Hant:")!!.source)
    }

    @Test
    fun `a converter script is not a stored pick`() {
        assertFalse(StoredTransliterationPick.isStored("phonetic"))
        assertFalse(StoredTransliterationPick.isStored("phonetic:hi"))
        assertFalse(StoredTransliterationPick.isStored(null))
        assertNull(StoredTransliterationPick.parse("phonetic"))
    }

    // UserSettingsResponse

    @Test
    fun `user settings read the content language and preferences, defaulting both`() {
        val settings = UserSettingsResponse.fromJson(obj("""{"content_language":"BO","preferences":{"reader":{"library":{}}}}"""))

        assertEquals("BO", settings.contentLanguage)
        assertTrue("reader" in settings.preferences)
        val bare = UserSettingsResponse.fromJson(obj("""{"content_language":3,"preferences":"x"}"""))
        assertNull(bare.contentLanguage)
        assertEquals(JsonObject(emptyMap()), bare.preferences)
        assertEquals(JsonPrimitive("BO"), obj("""{"content_language":"BO"}""")["content_language"])
    }
}
