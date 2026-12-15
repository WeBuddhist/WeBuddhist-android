package org.pecha.app.core.l10n

import android.util.Log

/** What the generated [WbStrings] reads through. */
interface StringLookup {
    /** The language the strings are in, as an app language tag (`bo`, `zh-Hans`). */
    val language: String

    fun text(key: String): String

    fun format(key: String, args: Map<String, Any>): String
}

/**
 * The strings of one language at one moment: Tolgee's live values over the
 * bundled ARBs. A new table is made whenever the language or the Tolgee
 * payload changes, so screens recompose with it.
 *
 * Lookup, as Flutter's `TolgeeBridge` + gen-l10n:
 * - Tolgee's value, when the payload is for this language and the value is
 *   not empty;
 * - else the bundled ARBs in [bundled] order: the language, then `zh` for
 *   `zh-Hans` (gen-l10n makes Simplified fall back to Traditional), then `en`;
 * - a placeholder key uses Tolgee's value only if it has a `{`, and falls
 *   back to the bundled one when it does not format, so a broken string
 *   published in Tolgee cannot take a screen down;
 * - nothing anywhere: the key itself, so a missing string is visible, never
 *   a crash.
 */
class StringTable(
    override val language: String,
    private val bundled: List<Map<String, String>>,
    private val remote: Map<String, String>? = null,
) : StringLookup {
    private fun remote(key: String): String? = remote?.get(key)?.takeIf { it.isNotEmpty() }

    private fun bundled(key: String): String? = bundled.firstNotNullOfOrNull { it[key] }

    override fun text(key: String): String = remote(key) ?: bundled(key) ?: key

    override fun format(key: String, args: Map<String, Any>): String {
        remote(key)?.takeIf { '{' in it }?.let { raw ->
            try {
                return MessageFormat.format(normalize(raw), args, language)
            } catch (e: MessageFormatException) {
                Log.w(TAG, "Tolgee value for $key does not format; using the bundled one: ${e.message}")
            }
        }
        for (table in bundled) {
            val raw = table[key] ?: continue
            try {
                return MessageFormat.format(raw, args, language)
            } catch (e: MessageFormatException) {
                Log.w(TAG, "Bundled value for $key does not format: ${e.message}")
            }
        }
        return key
    }

    private companion object {
        const val TAG = "Strings"

        /** Tolgee's plural editor can publish `other {…} }`; Flutter strips the space too. */
        val SPACE_BETWEEN_CLOSING_BRACES = Regex("""\}\s+(?=\})""")

        fun normalize(raw: String) = raw.replace(SPACE_BETWEEN_CLOSING_BRACES, "}")
    }
}
