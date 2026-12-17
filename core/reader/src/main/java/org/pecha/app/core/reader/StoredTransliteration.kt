package org.pecha.app.core.reader

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.string

/*
 * A transliteration the library stores, as the reader settings return it.
 * Ported from Flutter `reader/domain/transliteration/stored_transliteration.dart`
 * (WeBuddhist-app 19a2d0e2a): the model, its pick and `normalizeAudience`.
 * Choosing which one to show (`resolveStoredTransliteration`) and naming them
 * come with the on-device transliteration port.
 */

/**
 * A transliteration of a text that the library stores: a publisher's own
 * phonetics, or a reviewed Chinese transliteration. Its wording was chosen by
 * people, so a text that has any is shown through them and never through the
 * on-phone converter.
 */
data class StoredTransliteration(
    /** The library edition that holds the transliteration. */
    val editionId: String,
    /** ISO 15924 code of the script it is written in: `Latn`, `Hant`, `Cyrl`. */
    val script: String,
    /** Who it is written for: a language code where the library's value names a known language, else that value in lower case. Empty when none. */
    val audience: String,
    /** Where it comes from (a publisher's site); tells apart two that share [script] and [audience]. */
    val source: String? = null,
    /** The original changed after this was made and no editor has confirmed it since. */
    val stale: Boolean = false,
) {
    /** The pick that names this in the reader's script settings: by audience, script and source, so a pick holds on the next text that offers the same. */
    val pickId: String get() = StoredTransliterationPick(audience, script, source).id

    /** Language code whose font and numerals suit [script]. */
    val fontLanguage: String
        get() = when (script.lowercase()) {
            "hant", "hans", "hani" -> "zh"
            "cyrl" -> "mn"
            "deva" -> "hi"
            "tibt" -> "bo"
            "thai" -> "th"
            "mymr" -> "my"
            "sinh" -> "si"
            else -> "en"
        }

    val isLatin: Boolean get() = script.lowercase() == "latn"

    fun toJson(): JsonObject = buildJsonObject {
        put("edition_id", editionId)
        put("script", script)
        put("audience", audience)
        put("source", source)
        put("stale", stale)
    }

    companion object {
        /** From the library's values: [phoneticsFor] is free text there (`english` as well as `en`), so it is read through [normalizeAudience]. */
        fun fromLibrary(editionId: String, script: String?, phoneticsFor: String?, source: String?, stale: Boolean = false) = StoredTransliteration(
            editionId = editionId,
            script = script.orEmpty().trim(),
            audience = normalizeAudience(phoneticsFor),
            source = source?.trim()?.ifEmpty { null },
            stale = stale,
        )

        fun fromJson(json: JsonObject) = StoredTransliteration(
            editionId = json.string("edition_id").orEmpty(),
            script = json.string("script").orEmpty(),
            audience = json.string("audience").orEmpty(),
            source = json.string("source"),
            stale = json.bool("stale") ?: false,
        )
    }
}

/**
 * A script pick that names a [StoredTransliteration]:
 * `library:<audience>:<script>:<source>`. Every other pick names a script of
 * the on-phone converter.
 */
data class StoredTransliterationPick(val audience: String, val script: String, val source: String? = null) {
    val id: String get() = "$PREFIX$audience:$script:${source.orEmpty()}"

    val isLatin: Boolean get() = script.lowercase() == "latn"

    companion object {
        const val PREFIX = "library:"

        fun isStored(pick: String?): Boolean = pick != null && pick.startsWith(PREFIX)

        /** Null when [pick] is not a stored-transliteration pick. The source is often a URL, so only the first two colons divide it. */
        fun parse(pick: String?): StoredTransliterationPick? {
            if (pick == null || !isStored(pick)) return null
            val parts = pick.removePrefix(PREFIX).split(':')
            if (parts.size < 2) return null
            val source = parts.drop(2).joinToString(":")
            return StoredTransliterationPick(audience = parts[0], script = parts[1], source = source.ifEmpty { null })
        }
    }
}

/** Language names the library has been seen to use in `phonetics_for`, in English and lower case, with their codes. */
private val AUDIENCE_CODES = mapOf(
    "english" to "en", "french" to "fr", "spanish" to "es", "german" to "de", "italian" to "it",
    "russian" to "ru", "vietnamese" to "vi", "chinese" to "zh", "portuguese" to "pt", "dutch" to "nl",
    "polish" to "pl", "japanese" to "ja", "korean" to "ko", "hindi" to "hi", "nepali" to "ne",
    "mongolian" to "mn", "thai" to "th", "tibetan" to "bo", "indonesian" to "id",
)

/** A language tag: a two or three letter code, then perhaps a script or a region (`zh-Hant`, `pt_BR`). */
private val LANGUAGE_TAG = Regex("^([a-z]{2,3})(?:[-_](?:[a-z]{4}|[a-z]{2}|[0-9]{3}))?$")

/**
 * `phonetics_for` as the reader compares it. The library stores the value as
 * given, so both `en` and `english` arrive: a language's English name becomes
 * its code, a tag keeps its language (`zh-Hant` is `zh`), and anything else is
 * kept in lower case.
 */
fun normalizeAudience(phoneticsFor: String?): String {
    val value = phoneticsFor.orEmpty().trim().lowercase()
    if (value.isEmpty()) return ""
    return AUDIENCE_CODES[value] ?: LANGUAGE_TAG.find(value)?.groupValues?.get(1) ?: value
}
