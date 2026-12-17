package org.pecha.app.core.reader

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Ported from Flutter `reader_settings_sync_wire_test.dart`
 * (`ProviderReaderSyncStore`), `reader_layout_language_guard_test.dart`,
 * `reader_context_layout_prefs_test.dart` (the notifier) and
 * `reader_text_size_provider_test.dart`, plus the copy from Flutter's
 * `shared_preferences`.
 */
class ReaderSettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()
    private var file: File? = null

    /**
     * A store over a fresh file; [reopen] reads the last file again, as after
     * a restart. DataStore allows one store per file, so the last one is
     * closed first.
     */
    private fun store(reopen: Boolean = false): ReaderSettingsStore {
        if (reopen && file != null) {
            val last = scopes.removeAt(scopes.lastIndex)
            last.cancel()
            runBlocking { last.coroutineContext.job.join() }
        } else {
            file = File(folder.newFolder(), "${ReaderSettingsStore.NAME}.preferences_pb")
        }
        val target = file!!
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        return ReaderSettingsStore(PreferenceDataStoreFactory.create(scope = scope) { target }) { "en" }
    }

    @After fun stop() = scopes.forEach { it.cancel() }

    // ---- the synced settings, as the sync reads and writes them ----

    @Test
    fun `a new install reads as nothing to sync`() = runTest {
        val blocks = store().read()

        assertTrue(blocks.appearance.isEmpty())
        assertTrue(blocks.chant.isEmpty())
        assertNull(blocks.listLanguage)
    }

    @Test
    fun `settings from the server reach the store and read back`() = runTest {
        val store = store()
        val appearance = obj("background" to "plum", "original_step" to 6, "spacing" to "compact", "verse_numbers" to false)
        val chant = obj("translation_language" to "zh", "scripts" to obj("bo" to null))

        store.applyAppearance(appearance)
        store.applyChant(chant)
        store.applyListLanguage("hi")

        val blocks = store.read()
        assertEquals(appearance, blocks.appearance)
        assertEquals(chant, blocks.chant)
        assertEquals("hi", blocks.listLanguage)
        assertEquals("plum", store.appearance.first().background)
        assertEquals("hi", store.chantListLanguage.first())
    }

    @Test
    fun `empty blocks put the store back on its defaults`() = runTest {
        val store = store()
        store.applyAppearance(obj("background" to "plum"))
        store.applyChant(obj("translation_language" to "zh"))
        store.applyListLanguage("hi")

        store.applyAppearance(obj())
        store.applyChant(obj())
        store.applyListLanguage(null)

        val blocks = store.read()
        assertTrue(blocks.appearance.isEmpty())
        assertTrue(blocks.chant.isEmpty())
        assertNull(blocks.listLanguage)
        assertNull(store.chantListLanguage.first())
    }

    @Test
    fun `a font pick from the server survives the trip`() = runTest {
        val store = store()
        val appearance = obj("fonts" to obj("original" to obj("tibetan" to "jomolhari")))

        store.applyAppearance(appearance)

        assertEquals(appearance, store.read().appearance)
    }

    @Test
    fun `settings and the sync notes outlive a restart`() = runTest {
        val first = store()
        first.updateAppearance { it.copy(originalStep = 5, spacing = ReaderSpacing.RELAXED) }
        first.saveMarks("user-a", "{}")

        val again = store(reopen = true)

        assertEquals(ReaderAppearance(originalStep = 5, spacing = ReaderSpacing.RELAXED), again.appearance.first())
        assertEquals("user-a", again.owner())
        assertEquals("{}", again.synced())
    }

    @Test
    fun `steps stop at 1 and 7`() = runTest {
        val store = store()
        store.applyAppearance(obj("original_step" to 0, "translation_step" to 12))

        val appearance = store.appearance.first()
        assertEquals(1, appearance.originalStep)
        assertEquals(7, appearance.translationStep)
    }

    @Test
    fun `only a synced setting counts as a change to sync`() = runTest {
        val store = store()
        val before = store.read()

        store.setOriginalVisible(false)
        store.setScript("pi", "si")
        store.updateLayout(ReaderLayoutContext.EVENT) { it.copy(translationOn = false) }
        assertEquals("this device only", before, store.read())

        store.updateLayout(ReaderLayoutContext.CHANT) { it.copy(translationOn = false) }
        assertNotEquals(before, store.read())
    }

    @Test
    fun `a synced edit is announced`() = runTest {
        val store = store()

        // Real time: DataStore writes on its own threads. Edits repeat until the
        // watcher, which may subscribe after the first, sees one.
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                val next = async { store.syncedChanges.first() }
                var step = 0
                while (!next.isCompleted) {
                    store.updateAppearance { it.copy(originalStep = step++ % ReaderTextSteps.MAX + 1) }
                    delay(20)
                }
            }
        }
    }

    // ---- this device's settings ----

    @Test
    fun `script picks per language, null taking one away`() = runTest {
        val store = store()

        store.setScript("PI", "si")
        store.setScript("bo", "phonetic")
        store.setScript("bo", null)

        assertEquals(mapOf("pi" to "si"), store.scriptPreference.first())
    }

    @Test
    fun `the original shows and the second panel is off until changed`() = runTest {
        val store = store()
        assertTrue(store.originalVisible.first())
        assertFalse(store.secondaryEnabled.first())

        store.setOriginalVisible(false)
        store.setSecondaryEnabled(true)

        assertFalse(store.originalVisible.first())
        assertTrue(store.secondaryEnabled.first())
    }

    // ---- context picks (Flutter ReaderContextLayoutNotifier) ----

    @Test
    fun `contexts do not share picks`() = runTest {
        val store = store()

        store.updateLayout(ReaderLayoutContext.EVENT) { it.copy(translationOn = false) }

        assertEquals(false, store.layout(ReaderLayoutContext.EVENT).first().translationOn)
        assertEquals(ReaderContextLayoutPrefs.EMPTY, store.layout(ReaderLayoutContext.PLAN).first())
        assertEquals(ReaderContextLayoutPrefs.EMPTY, store.layout(ReaderLayoutContext.CHANT).first())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `the library has no picks of its own`() {
        store().layout(ReaderLayoutContext.LIBRARY)
    }

    // ---- ReaderLayoutLanguageGuard ----

    private val contexts = listOf(ReaderLayoutContext.EVENT, ReaderLayoutContext.PLAN, ReaderLayoutContext.CHANT)

    /** Picks in every context, plus the library's app-wide reader settings. */
    private suspend fun ReaderSettingsStore.storePicks() {
        contexts.forEach { context -> updateLayout(context) { it.copy(translationOn = false) } }
        setOriginalVisible(false)
        setScript("bo", "phonetic")
    }

    @Test
    fun `a new language drops the event, plan and chant picks`() = runTest {
        val store = store()
        store.syncLayoutLanguage("en")
        store.storePicks()

        assertTrue(store.syncLayoutLanguage("hi"))

        for (context in contexts) assertEquals(context.name, ReaderContextLayoutPrefs.EMPTY, store.layout(context).first())
    }

    @Test
    fun `library reading keeps its settings`() = runTest {
        val store = store()
        store.syncLayoutLanguage("en")
        store.storePicks()

        store.syncLayoutLanguage("hi")

        assertFalse(store.originalVisible.first())
        assertEquals(mapOf("bo" to "phonetic"), store.scriptPreference.first())
    }

    @Test
    fun `the same language keeps the picks, whatever the case`() = runTest {
        val store = store()
        store.syncLayoutLanguage("zh-Hans")
        store.storePicks()

        assertFalse(store.syncLayoutLanguage("ZH-HANS"))

        assertEquals(false, store.layout(ReaderLayoutContext.EVENT).first().translationOn)
    }

    @Test
    fun `the first run records the language and keeps what is there`() = runTest {
        val store = store()
        store.storePicks()

        assertFalse(store.syncLayoutLanguage("hi"))
        assertEquals(false, store.layout(ReaderLayoutContext.PLAN).first().translationOn)

        assertTrue("the language was recorded", store.syncLayoutLanguage("en"))
    }

    @Test
    fun `switching away and back drops the picks each time`() = runTest {
        val store = store()
        store.syncLayoutLanguage("en")
        store.storePicks()
        assertTrue(store.syncLayoutLanguage("hi"))

        store.storePicks()
        assertTrue(store.syncLayoutLanguage("en"))
        assertEquals(ReaderContextLayoutPrefs.EMPTY, store.layout(ReaderLayoutContext.PLAN).first())
    }

    @Test
    fun `two quick changes leave the later language as the stamp`() = runTest {
        val store = store()
        store.syncLayoutLanguage("en")

        val first = launch(Dispatchers.IO) { store.syncLayoutLanguage("hi") }
        first.join()
        store.syncLayoutLanguage("bo")

        // Picks made under Tibetan now survive the next open.
        store.storePicks()
        assertFalse(store.syncLayoutLanguage("bo"))
        assertEquals(false, store.layout(ReaderLayoutContext.EVENT).first().translationOn)
    }

    // ---- moving over from Flutter ----

    private fun flutterDouble(value: Double) = ReaderSettingsStore.FLUTTER_DOUBLE_PREFIX + value

    /** What `FlutterSharedPreferences.xml` hands back, its `flutter.` prefix removed. */
    private val flutterPrefs = mapOf(
        "reader_background" to "sky",
        "reader_original_step" to 5L,
        "reader_translation_step" to 2L,
        "reader_spacing" to "relaxed",
        "reader_fonts" to """{"original":{"tibetan":"jomolhari"}}""",
        "reader_verse_numbers" to false,
        "reader_script_preference" to """{"pi":"si"}""",
        "reader_original_visible" to false,
        "reader_secondary_enabled" to true,
        "reader_layout_chant" to """{"translationLanguage":"zh"}""",
        "reader_layout_event" to """{"translationOn":false}""",
        "reader_layouts_language" to "en",
        "chant_list_language" to "hi",
        "reader_settings_owner" to "auth0|x",
        "reader_settings_synced" to """{"reader_appearance":{"background":"sky"},"chant":{},"chant_list_language":"hi"}""",
        "font_size" to flutterDouble(28.0),
        "locale" to "bo",
    )

    @Test
    fun `every reader setting and both sync notes move over`() = runTest {
        val store = store()

        store.importFlutter(flutterPrefs)

        assertEquals(
            ReaderAppearance(background = "sky", originalStep = 5, translationStep = 2, spacing = ReaderSpacing.RELAXED, fonts = mapOf("original" to mapOf("tibetan" to "jomolhari")), verseNumbers = false),
            store.appearance.first(),
        )
        assertEquals(mapOf("pi" to "si"), store.scriptPreference.first())
        assertFalse(store.originalVisible.first())
        assertTrue(store.secondaryEnabled.first())
        assertEquals("zh", store.layout(ReaderLayoutContext.CHANT).first().translationLanguage)
        assertEquals(false, store.layout(ReaderLayoutContext.EVENT).first().translationOn)
        assertFalse("still under the language they were made in", store.syncLayoutLanguage("en"))
        assertEquals("hi", store.chantListLanguage.first())
        assertEquals("auth0|x", store.owner())
        assertEquals(flutterPrefs["reader_settings_synced"], store.synced())
    }

    @Test
    fun `picks Flutter stamped with another content language are kept`() = runTest {
        val store = store()

        store.importFlutter(mapOf("reader_layouts_language" to "bo", "reader_layout_chant" to """{"translationLanguage":"zh"}"""))

        assertFalse("not stamped, so nothing to drop", store.syncLayoutLanguage("en"))
        assertEquals("zh", store.layout(ReaderLayoutContext.CHANT).first().translationLanguage)
    }

    @Test
    fun `the old font size picks the steps when none were saved`() = runTest {
        val store = store()

        store.importFlutter(mapOf("font_size" to flutterDouble(18.0)))
        assertEquals(3, store.appearance.first().originalStep)

        val other = store()
        other.importFlutter(mapOf("font_size" to flutterDouble(28.0), "reader_spacing" to "compact"))
        assertEquals(ReaderAppearance(originalStep = 6, translationStep = 6, spacing = ReaderSpacing.COMPACT), other.appearance.first())
    }

    @Test
    fun `saved steps win over the old size`() = runTest {
        val store = store()

        store.importFlutter(mapOf("font_size" to flutterDouble(44.0), "reader_original_step" to 2L, "reader_translation_step" to 5L))

        val appearance = store.appearance.first()
        assertEquals(2, appearance.originalStep)
        assertEquals(5, appearance.translationStep)
    }

    @Test
    fun `a value already set here is kept`() = runTest {
        val store = store()
        store.updateAppearance { it.copy(background = "gold") }
        store.saveMarks("native-user", "{}")

        store.importFlutter(flutterPrefs)

        assertEquals("gold", store.appearance.first().background)
        assertEquals("native-user", store.owner())
        assertEquals("what was not set here still moves", "hi", store.chantListLanguage.first())
    }

    @Test
    fun `a value of the wrong type is skipped`() = runTest {
        val store = store()

        store.importFlutter(mapOf("reader_verse_numbers" to "no", "reader_original_step" to "5", "reader_background" to 7L))

        assertEquals(ReaderAppearance.DEFAULT, store.appearance.first())
    }

    @Test
    fun `nothing from Flutter leaves the defaults`() = runTest {
        val store = store()

        store.importFlutter(emptyMap())

        assertEquals(ReaderAppearance.DEFAULT, store.appearance.first())
        assertNull(store.owner())
    }
}
