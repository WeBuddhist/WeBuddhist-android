package org.pecha.app.core.library

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.string

/*
 * Texts, editions and languages of the library API. Ported from Flutter
 * `library/data/models/` (`library_text.dart`, `library_edition.dart`,
 * `library_language.dart`, `library_license.dart`) (WeBuddhist-app 19a2d0e2a).
 */

/** A text from `GET /v2/texts`; equal by [id]. */
class LibraryText(
    val id: String,
    val title: Map<String, String>,
    val language: String,
    val commentaryOf: String? = null,
    val translationOf: String? = null,
    val license: String? = null,
    /**
     * The editions the text is read in. The library also lists the text's
     * [transliterations] among its editions (and first); they are left out
     * here, since a transliteration is shown through the edition it renders,
     * never opened or counted as an edition of its own.
     */
    val editions: List<String> = emptyList(),
    /** Ids of the text's stored transliteration editions. */
    val transliterations: List<String> = emptyList(),
    val translations: List<String> = emptyList(),
    val commentaries: List<String> = emptyList(),
    val tagIds: List<String> = emptyList(),
    /** Performances of this text (`/v2/texts/{id}/audios` lists them). */
    val audioIds: List<String> = emptyList(),
) {
    /** Title in the text's own language, else any title, else empty. */
    val displayTitle: String
        get() = title[language]?.takeIf { it.isNotEmpty() } ?: title.values.firstOrNull().orEmpty()

    val primaryEditionId: String? get() = editions.firstOrNull()

    /** Commentaries are the only related texts not shown as versions. */
    val isCommentary: Boolean get() = !commentaryOf.isNullOrEmpty()

    val isTranslation: Boolean get() = !translationOf.isNullOrEmpty()

    override fun equals(other: Any?) = other is LibraryText && other.id == id

    override fun hashCode() = id.hashCode()

    override fun toString() = "LibraryText($id)"

    companion object {
        /** Null without an `id`: there is nothing to open. */
        fun fromJson(json: JsonObject): LibraryText? {
            val id = json.nonBlank("id") ?: return null
            val transliterations = json.stringList("transliterations")
            val skipped = transliterations.toSet()
            return LibraryText(
                id = id,
                title = json.stringMap("title"),
                language = json.string("language").orEmpty(),
                commentaryOf = json.string("commentary_of"),
                translationOf = json.string("translation_of"),
                license = json.string("license"),
                editions = json.stringList("editions").filterNot { it in skipped },
                transliterations = transliterations,
                translations = json.stringList("translations"),
                commentaries = json.stringList("commentaries"),
                tagIds = json.stringList("tag_ids"),
                audioIds = json.stringList("audios"),
            )
        }
    }
}

data class LibraryTextPage(
    override val items: List<LibraryText>,
    override val hasMore: Boolean,
    val offset: Int,
    val limit: Int,
) : LibraryPage<LibraryText> {
    companion object {
        fun fromJson(json: JsonObject): LibraryTextPage =
            json.page(LibraryText::fromJson).let { LibraryTextPage(it.items, it.hasMore, it.offset, it.limit) }
    }
}

/**
 * The edition a transliteration renders; [stale] once that edition's
 * content changed after the transliteration was made.
 */
data class LibraryTransliterationSource(val editionId: String, val stale: Boolean = false) {
    companion object {
        fun fromJson(json: JsonObject?): LibraryTransliterationSource? {
            val editionId = json?.string("edition_id")?.ifEmpty { null } ?: return null
            return LibraryTransliterationSource(editionId, json.bool("stale") ?: false)
        }
    }
}

/**
 * An edition from `GET /v2/editions/{id}`; [source] feeds the panel metadata.
 *
 * A stored transliteration (a publisher's phonetics, a reviewed Chinese
 * transliteration) is an edition of the same text with [type]
 * `transliteration`: [script] is the ISO 15924 code it is written in,
 * [phoneticsFor] who it is written for, and [transliterationOf] the edition
 * it renders, segment by segment through `reference`.
 */
data class LibraryEdition(
    val id: String,
    val textId: String,
    val type: String? = null,
    val source: String? = null,
    val script: String? = null,
    val phoneticsFor: String? = null,
    val transliterationOf: LibraryTransliterationSource? = null,
    /** Ids of the transliteration editions that render this edition. */
    val transliterations: List<String> = emptyList(),
) {
    val isTransliteration: Boolean get() = type == TRANSLITERATION_TYPE || transliterationOf != null

    companion object {
        const val TRANSLITERATION_TYPE = "transliteration"

        /** Null without an `id`. */
        fun fromJson(json: JsonObject): LibraryEdition? {
            val id = json.nonBlank("id") ?: return null
            return LibraryEdition(
                id = id,
                textId = json.string("text_id").orEmpty(),
                type = json.string("type"),
                source = json.string("source"),
                script = json.string("script"),
                phoneticsFor = json.string("phonetics_for"),
                transliterationOf = LibraryTransliterationSource.fromJson(json.obj("transliteration_of")),
                transliterations = json.stringList("transliterations"),
            )
        }
    }
}

/** A row of `GET /v2/languages`. */
data class LibraryLanguage(val code: String, val name: String) {
    companion object {
        fun fromJson(json: JsonObject) = LibraryLanguage(
            code = json.string("code").orEmpty(),
            name = json.string("name").orEmpty(),
        )
    }
}

/** License values the library uses on texts ([LibraryText.license]). */
object LibraryLicense {
    const val CC0 = "cc0"
    const val PUBLIC_DOMAIN = "public"

    /**
     * The only licenses the app shows: anything else, `unknown` included, may
     * be copyrighted. Sent as repeated `license` keys (any of them matches).
     */
    val allowed: List<String> = listOf(CC0, PUBLIC_DOMAIN)

    /**
     * Screen-cache param for lists filtered by [allowed]. Lists stored before
     * the filter (or under another allowed set) have a different key, so they
     * are never shown again, not even offline.
     */
    val cacheKeyParam: String = "license-${allowed.joinToString("-")}"
}
