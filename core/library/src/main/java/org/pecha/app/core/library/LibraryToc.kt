package org.pecha.app.core.library

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.double
import org.pecha.app.core.json.int
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * Tables of contents and content search of the library API. Ported from
 * Flutter `library/data/models/` (`library_toc.dart`,
 * `library_search_result.dart`) (WeBuddhist-app 19a2d0e2a).
 */

/** A heading of an edition's table of contents; [spanEnd] is exclusive. */
data class LibraryTocSection(
    val id: String,
    val title: Map<String, String>,
    val spanStart: Int,
    val spanEnd: Int,
    val subsections: List<LibraryTocSection> = emptyList(),
) {
    /** Title in [language], else any title, else null. */
    fun titleFor(language: String): String? =
        title[language]?.takeIf { it.isNotEmpty() } ?: title.values.firstOrNull { it.isNotEmpty() }

    operator fun contains(offset: Int): Boolean = offset >= spanStart && offset < spanEnd

    companion object {
        /** Null without an `id`; so is a subsection without one. */
        fun fromJson(json: JsonObject): LibraryTocSection? {
            val id = json.nonBlank("id") ?: return null
            val span = json.obj("span")
            return LibraryTocSection(
                id = id,
                title = json.stringMap("title"),
                spanStart = span?.int("start") ?: 0,
                spanEnd = span?.int("end") ?: 0,
                subsections = json.objects("subsections").mapNotNull(::fromJson),
            )
        }
    }
}

/**
 * A heading of an edition's table of contents placed on its verses: the
 * first verse it holds ([segmentId], numbered [number]) and the number of
 * its last ([endNumber]). [depth] is 0 for a top-level heading.
 * [opensText] when no verse comes before it.
 */
data class LibraryOutlineEntry(
    val id: String,
    val parentId: String? = null,
    val depth: Int,
    val title: Map<String, String>,
    val segmentId: String,
    val number: Int,
    val endNumber: Int,
    val opensText: Boolean = false,
)

/** One entry of `GET /v2/editions/{id}/table-of-contents`. */
data class LibraryTableOfContents(
    val id: String,
    val editionId: String,
    val textId: String,
    val sections: List<LibraryTocSection>,
) {
    companion object {
        fun fromJson(json: JsonObject) = LibraryTableOfContents(
            id = json.string("id").orEmpty(),
            editionId = json.string("edition_id").orEmpty(),
            textId = json.string("text_id").orEmpty(),
            sections = json.objects("sections").mapNotNull(LibraryTocSection::fromJson),
        )
    }
}

/** A hit from `GET /v2/content-search`. */
data class LibrarySearchResult(
    val textId: String,
    val editionId: String,
    val segmentIds: List<String>,
    val context: String,
    val score: Double,
) {
    companion object {
        fun fromJson(json: JsonObject) = LibrarySearchResult(
            textId = json.string("text_id").orEmpty(),
            editionId = json.string("edition_id").orEmpty(),
            segmentIds = json.stringList("segment_ids"),
            context = json.string("context").orEmpty(),
            score = json.double("score") ?: 0.0,
        )
    }
}
