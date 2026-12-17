package org.pecha.app.core.reader

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Takes over the reader settings the Flutter app left in `shared_preferences`. */
fun interface FlutterReaderSettingsImport {
    /** [prefs]: the Flutter values without their `flutter.` prefix. A value already set here is kept. */
    suspend fun importFlutter(prefs: Map<String, Any?>)
}

/**
 * The reader's settings on the device, under the keys the Flutter app used
 * (`StorageKeys`), so moving them over is a copy:
 *
 * - Synced with the account: the appearance, the chant context's picks and
 *   the chant list language.
 * - This device only: script per source language, original shown, second
 *   panel on, and the event and plan contexts' picks.
 *
 * Also keeps the sync's two notes ([ReaderSyncMarks]). Each edit is one
 * DataStore transaction, so an edit made while another is being written is
 * never lost.
 */
class ReaderSettingsStore(
    private val store: DataStore<Preferences>,
    private val contentLanguage: suspend () -> String,
) : ReaderSyncLocalStore, ReaderSyncMarks, FlutterReaderSettingsImport {

    val appearance: Flow<ReaderAppearance> = store.data.map(::appearanceOf).distinctUntilChanged()

    suspend fun updateAppearance(edit: (ReaderAppearance) -> ReaderAppearance) {
        store.edit { prefs -> writeAppearance(prefs, edit(appearanceOf(prefs))) }
    }

    /** Source language → transliteration script id the reader shows it in (e.g. `pi` → `si`). */
    val scriptPreference: Flow<Map<String, String>> =
        store.data.map { decodeStringMap(it[SCRIPT_PREFERENCE]) }.distinctUntilChanged()

    /** Records [scriptId] for [language]; null takes the pick away. */
    suspend fun setScript(language: String, scriptId: String?) {
        val key = normalizeLanguage(language)
        store.edit { prefs ->
            val picks = decodeStringMap(prefs[SCRIPT_PREFERENCE])
            prefs[SCRIPT_PREFERENCE] = encodeStringMap(if (scriptId == null) picks - key else picks + (key to scriptId))
        }
    }

    /** Whether the original shows when a translation is on; on until switched off. */
    val originalVisible: Flow<Boolean> = store.data.map { it[ORIGINAL_VISIBLE] ?: true }.distinctUntilChanged()

    suspend fun setOriginalVisible(visible: Boolean) {
        store.edit { it[ORIGINAL_VISIBLE] = visible }
    }

    /** Whether the second panel is on; off until switched on. */
    val secondaryEnabled: Flow<Boolean> = store.data.map { it[SECONDARY_ENABLED] ?: false }.distinctUntilChanged()

    suspend fun setSecondaryEnabled(enabled: Boolean) {
        store.edit { it[SECONDARY_ENABLED] = enabled }
    }

    /** The picks made inside [context]. The library uses the app-wide settings above instead. */
    fun layout(context: ReaderLayoutContext): Flow<ReaderContextLayoutPrefs> {
        requireContext(context)
        return store.data.map { layoutOf(it, context) }.distinctUntilChanged()
    }

    suspend fun updateLayout(context: ReaderLayoutContext, edit: (ReaderContextLayoutPrefs) -> ReaderContextLayoutPrefs) {
        requireContext(context)
        store.edit { prefs ->
            val current = layoutOf(prefs, context)
            val next = edit(current)
            if (next != current) prefs[layoutKey(context)] = next.encode()
        }
    }

    /**
     * Ties the event, chant and plan picks to the content language they were
     * made under (Flutter `ReaderLayoutLanguageGuard`): when [language] is
     * not that one they are dropped, so the reader starts from its defaults.
     * Picks stored before any language was recorded count as made under
     * [language]. Returns whether anything was dropped.
     */
    suspend fun syncLayoutLanguage(language: String): Boolean {
        val current = normalizeLanguage(language)
        if (current.isEmpty()) return false
        var reset = false
        store.edit { prefs ->
            val stamped = prefs[LAYOUTS_LANGUAGE]
            reset = stamped != null && normalizeLanguage(stamped) != current
            if (reset) CONTEXTS.forEach { prefs.remove(layoutKey(it)) }
            if (stamped != current) prefs[LAYOUTS_LANGUAGE] = current
        }
        return reset
    }

    /** The chant list's language as picked, or null to follow the content language. */
    val chantListLanguage: Flow<String?> = store.data.map { it[CHANT_LIST_LANGUAGE]?.takeIf(String::isNotEmpty) }.distinctUntilChanged()

    suspend fun setChantListLanguage(language: String?) {
        store.edit { if (language.isNullOrEmpty()) it.remove(CHANT_LIST_LANGUAGE) else it[CHANT_LIST_LANGUAGE] = language }
    }

    /** Emits when a synced setting changes, for [ReaderSettingsSync.onLocalChanged]. */
    val syncedChanges: Flow<Unit> = store.data.map(::blocksOf).distinctUntilChanged().drop(1).map { }

    // ---- ReaderSyncLocalStore ----

    override suspend fun read(): ReaderSyncBlocks = blocksOf(store.data.first())

    override suspend fun contentLanguage(): String = contentLanguage.invoke()

    override suspend fun applyAppearance(appearance: JsonObject) {
        store.edit { writeAppearance(it, ReaderAppearance.fromWire(appearance)) }
    }

    override suspend fun applyChant(chant: JsonObject) {
        store.edit { it[layoutKey(ReaderLayoutContext.CHANT)] = ReaderContextLayoutPrefs.fromWire(chant).encode() }
    }

    override suspend fun applyListLanguage(language: String?) = setChantListLanguage(language)

    // ---- ReaderSyncMarks ----

    override suspend fun owner(): String? = store.data.first()[SETTINGS_OWNER]

    override suspend fun synced(): String? = store.data.first()[SETTINGS_SYNCED]

    override suspend fun saveMarks(owner: String, synced: String) {
        store.edit {
            it[SETTINGS_OWNER] = owner
            it[SETTINGS_SYNCED] = synced
        }
    }

    // ---- FlutterReaderSettingsImport ----

    /**
     * `shared_preferences` on Android keeps an int as a Long, a bool as a
     * Boolean, and a double as a String after [FLUTTER_DOUBLE_PREFIX]. A
     * value of another type than expected is skipped. When the size steps
     * were never saved, the old single font size picks them, as Flutter's
     * reader does on its first load.
     *
     * `reader_layouts_language` is not copied: Flutter stamped it with the
     * content language, which this app does not have yet, so comparing it
     * with the app language would drop the picks. Unstamped, the first check
     * counts them as made under the language the app starts in, Flutter's
     * rule for picks saved before the stamp existed.
     */
    override suspend fun importFlutter(prefs: Map<String, Any?>) {
        store.edit { native ->
            for ((key, value) in prefs) {
                when {
                    key in STRING_KEYS || key.startsWith(LAYOUT_PREFIX) -> (value as? String)?.let { native.putIfAbsent(stringPreferencesKey(key), it) }
                    key in INT_KEYS -> (value as? Number)?.toInt()?.let { native.putIfAbsent(intPreferencesKey(key), it) }
                    key in BOOLEAN_KEYS -> (value as? Boolean)?.let { native.putIfAbsent(booleanPreferencesKey(key), it) }
                }
            }
            val noSteps = ORIGINAL_STEP !in native && TRANSLATION_STEP !in native
            val legacy = flutterDouble(prefs[LEGACY_FONT_SIZE])
            if (noSteps && legacy != null) {
                val step = ReaderTextSteps.forLegacyFontSize(legacy)
                native[ORIGINAL_STEP] = step
                native[TRANSLATION_STEP] = step
            }
        }
    }

    private fun <T> MutablePreferences.putIfAbsent(key: Preferences.Key<T>, value: T) {
        if (key !in this) this[key] = value
    }

    private fun blocksOf(prefs: Preferences) = ReaderSyncBlocks(
        appearance = appearanceOf(prefs).toWire(),
        chant = layoutOf(prefs, ReaderLayoutContext.CHANT).toWire(),
        listLanguage = prefs[CHANT_LIST_LANGUAGE]?.takeIf(String::isNotEmpty),
    )

    private fun requireContext(context: ReaderLayoutContext) =
        require(context != ReaderLayoutContext.LIBRARY) { "The library reads the app-wide settings, not a context's picks" }

    companion object {
        /** The DataStore file name. */
        const val NAME = "reader_settings"

        /** How `shared_preferences` marks a double stored as a String. */
        const val FLUTTER_DOUBLE_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu"

        private val BACKGROUND = stringPreferencesKey("reader_background")
        private val ORIGINAL_STEP = intPreferencesKey("reader_original_step")
        private val TRANSLATION_STEP = intPreferencesKey("reader_translation_step")
        private val SPACING = stringPreferencesKey("reader_spacing")
        private val FONTS = stringPreferencesKey("reader_fonts")
        private val VERSE_NUMBERS = booleanPreferencesKey("reader_verse_numbers")
        private val SCRIPT_PREFERENCE = stringPreferencesKey("reader_script_preference")
        private val ORIGINAL_VISIBLE = booleanPreferencesKey("reader_original_visible")
        private val SECONDARY_ENABLED = booleanPreferencesKey("reader_secondary_enabled")
        private val LAYOUTS_LANGUAGE = stringPreferencesKey("reader_layouts_language")
        private val CHANT_LIST_LANGUAGE = stringPreferencesKey("chant_list_language")
        private val SETTINGS_OWNER = stringPreferencesKey("reader_settings_owner")
        private val SETTINGS_SYNCED = stringPreferencesKey("reader_settings_synced")
        private const val LAYOUT_PREFIX = "reader_layout_"
        private const val LEGACY_FONT_SIZE = "font_size"

        /** The contexts with their own picks. */
        private val CONTEXTS = ReaderLayoutContext.entries - ReaderLayoutContext.LIBRARY

        private val STRING_KEYS = listOf(BACKGROUND, SPACING, FONTS, SCRIPT_PREFERENCE, CHANT_LIST_LANGUAGE, SETTINGS_OWNER, SETTINGS_SYNCED).map { it.name }
        private val INT_KEYS = listOf(ORIGINAL_STEP, TRANSLATION_STEP).map { it.name }
        private val BOOLEAN_KEYS = listOf(VERSE_NUMBERS, ORIGINAL_VISIBLE, SECONDARY_ENABLED).map { it.name }

        private fun layoutKey(context: ReaderLayoutContext) = stringPreferencesKey(LAYOUT_PREFIX + context.key)

        private fun layoutOf(prefs: Preferences, context: ReaderLayoutContext): ReaderContextLayoutPrefs =
            prefs[layoutKey(context)]?.let(ReaderContextLayoutPrefs::decode) ?: ReaderContextLayoutPrefs.EMPTY

        private fun appearanceOf(prefs: Preferences) = ReaderAppearance(
            background = ReaderBackgrounds.of(prefs[BACKGROUND]),
            originalStep = ReaderTextSteps.clamp(prefs[ORIGINAL_STEP] ?: ReaderTextSteps.DEFAULT),
            translationStep = ReaderTextSteps.clamp(prefs[TRANSLATION_STEP] ?: ReaderTextSteps.DEFAULT),
            spacing = ReaderSpacing.of(prefs[SPACING]),
            fonts = ReaderAppearance.decodeFonts(prefs[FONTS]),
            verseNumbers = prefs[VERSE_NUMBERS] ?: true,
        )

        private fun writeAppearance(prefs: MutablePreferences, appearance: ReaderAppearance) {
            prefs[BACKGROUND] = appearance.background
            prefs[ORIGINAL_STEP] = appearance.originalStep
            prefs[TRANSLATION_STEP] = appearance.translationStep
            prefs[SPACING] = appearance.spacing.key
            if (appearance.fonts.isEmpty()) prefs.remove(FONTS) else prefs[FONTS] = ReaderAppearance.encodeFonts(appearance.fonts)
            prefs[VERSE_NUMBERS] = appearance.verseNumbers
        }

        /** Flutter `ReaderScriptPreferenceNotifier.decode`: string values only, anything unreadable is empty. */
        private fun decodeStringMap(source: String?): Map<String, String> {
            if (source.isNullOrEmpty()) return emptyMap()
            val json = runCatching { Json.parseToJsonElement(source) }.getOrNull() as? JsonObject ?: return emptyMap()
            return json.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.takeIf { it.isString }?.let { key to it.content } }.toMap()
        }

        private fun encodeStringMap(map: Map<String, String>) = JsonObject(map.mapValues { JsonPrimitive(it.value) }).toString()

        private fun flutterDouble(value: Any?): Double? = when (value) {
            is Number -> value.toDouble()
            is String -> value.removePrefix(FLUTTER_DOUBLE_PREFIX).takeIf { value.startsWith(FLUTTER_DOUBLE_PREFIX) }?.toDoubleOrNull()
            else -> null
        }
    }
}
