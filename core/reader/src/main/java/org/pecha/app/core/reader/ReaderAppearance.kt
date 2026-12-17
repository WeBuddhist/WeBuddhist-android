package org.pecha.app.core.reader

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs

/** Page backgrounds by the name Flutter stores (`ReaderBackground`); the colours come with the reader screen. */
object ReaderBackgrounds {
    const val DEFAULT = "ricePaper"
    val NAMES = listOf(DEFAULT, "gold", "sky", "white", "plum", "templeRed", "robeSaffron")

    /** A name this app does not know reads as the default. */
    fun of(name: String?): String = name?.takeIf { it in NAMES } ?: DEFAULT
}

enum class ReaderSpacing {
    COMPACT, NORMAL, RELAXED;

    /** Flutter's enum name, as stored and synced. */
    val key: String get() = name.lowercase()

    companion object {
        fun of(key: String?): ReaderSpacing = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

/** The reader's size steps (Flutter `ReaderTextSize`). */
object ReaderTextSteps {
    const val MIN = 1
    const val MAX = 7
    const val DEFAULT = 3
    val SCALES = listOf(0.85, 0.9, 1.0, 1.15, 1.3, 1.5, 1.75)

    /** The single font size before steps existed; 18 is step 3. */
    private const val LEGACY_DEFAULT_FONT_SIZE = 18.0

    fun clamp(step: Int): Int = step.coerceIn(MIN, MAX)

    /** The step whose scale is nearest an old font size; the lower one on a tie. */
    fun forLegacyFontSize(fontSize: Double): Int {
        val scale = fontSize / LEGACY_DEFAULT_FONT_SIZE
        return SCALES.indices.minBy { abs(SCALES[it] - scale) } + 1
    }
}

/**
 * The Display sheet's settings as one value, the part of the reader
 * settings that follows the account (Flutter `ReaderAppearancePrefs`).
 *
 * [fonts] maps a line (`original`, `translation`) to the font id picked per
 * script, as Flutter stores it. Ids are kept as they are: the reader screen,
 * which owns the font catalogue, shows the default for one it does not know.
 */
data class ReaderAppearance(
    val background: String = ReaderBackgrounds.DEFAULT,
    val originalStep: Int = ReaderTextSteps.DEFAULT,
    val translationStep: Int = ReaderTextSteps.DEFAULT,
    val spacing: ReaderSpacing = ReaderSpacing.NORMAL,
    val fonts: Map<String, Map<String, String>> = emptyMap(),
    val verseNumbers: Boolean = true,
) {
    /** Server shape; a setting left at its default is not sent. */
    fun toWire(): JsonObject = buildJsonObject {
        if (background != ReaderBackgrounds.DEFAULT) put("background", background)
        if (originalStep != ReaderTextSteps.DEFAULT) put("original_step", originalStep)
        if (translationStep != ReaderTextSteps.DEFAULT) put("translation_step", translationStep)
        if (fonts.isNotEmpty()) put("fonts", fontsJson(fonts))
        if (spacing != ReaderSpacing.NORMAL) put("spacing", spacing.key)
        if (!verseNumbers) put("verse_numbers", false)
    }

    companion object {
        val DEFAULT = ReaderAppearance()

        /** The lines fonts are picked for. */
        val FONT_LINES = listOf("original", "translation")

        /** Reads [toWire]'s output. A value this app does not recognise reads as the default. */
        fun fromWire(json: JsonObject) = ReaderAppearance(
            background = ReaderBackgrounds.of(json.text("background")),
            originalStep = json.step("original_step"),
            translationStep = json.step("translation_step"),
            spacing = ReaderSpacing.of(json.text("spacing")),
            fonts = (json["fonts"] as? JsonObject)?.let(::fontsOf).orEmpty(),
            verseNumbers = (json["verse_numbers"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: true,
        )

        /** Font picks as stored under `reader_fonts`; anything unreadable is dropped. */
        fun decodeFonts(source: String?): Map<String, Map<String, String>> {
            if (source.isNullOrEmpty()) return emptyMap()
            val json = runCatching { Json.parseToJsonElement(source) }.getOrNull() as? JsonObject ?: return emptyMap()
            return fontsOf(json)
        }

        fun encodeFonts(fonts: Map<String, Map<String, String>>): String = fontsJson(fonts).toString()

        private fun fontsOf(json: JsonObject): Map<String, Map<String, String>> = FONT_LINES.mapNotNull { line ->
            val scripts = (json[line] as? JsonObject)
                ?.mapNotNull { (script, id) -> (id as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }?.let { script to it } }
                ?.toMap()
            scripts?.takeIf { it.isNotEmpty() }?.let { line to it }
        }.toMap()

        private fun fontsJson(fonts: Map<String, Map<String, String>>) =
            JsonObject(fonts.mapValues { (_, scripts) -> JsonObject(scripts.mapValues { JsonPrimitive(it.value) }) })

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** A number cut to a whole step, as Flutter's `toInt` does, then kept in range. */
        private fun JsonObject.step(key: String): Int {
            val value = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull ?: return ReaderTextSteps.DEFAULT
            return ReaderTextSteps.clamp(value.toInt())
        }
    }
}
