package org.pecha.app.core.texts

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.string

/*
 * A text's details, one reader page of it, and its outline. Ported from
 * Flutter `texts/data/models/` (`text_detail.dart`, `text/reader_response.dart`,
 * `text/text_outline.dart`), `texts/constants/text_details_constants.dart` and
 * `TextDetailsParams` (`texts/presentation/providers/texts_provider.dart`)
 * (WeBuddhist-app 19a2d0e2a).
 */

/** Segments per page when the caller does not ask for a window; the reader's paging and the plan-window threshold key off it. */
const val TEXT_DETAILS_DEFAULT_PAGE_SIZE = 20

data class TextDetail(
    val id: String,
    val pechaTextId: String? = null,
    val title: String,
    val language: String,
    val type: String,
    val groupId: String,
    val summary: String? = null,
    val isPublished: Boolean,
    val createdDate: String,
    val updatedDate: String,
    val publishedDate: String,
    val publishedBy: String,
    val categories: List<String>? = null,
    val views: Int? = null,
    val likes: List<String>? = null,
    val sourceLink: String? = null,
    val ranking: Int? = null,
    val license: String? = null,
    val parentId: String? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("pecha_text_id", pechaTextId)
        put("title", title)
        put("language", language)
        put("type", type)
        put("group_id", groupId)
        put("summary", summary)
        put("is_published", isPublished)
        put("created_date", createdDate)
        put("updated_date", updatedDate)
        put("published_date", publishedDate)
        put("published_by", publishedBy)
        put("categories", categories?.let(::stringsJson) ?: JsonNull)
        put("views", views)
        put("likes", likes?.let(::stringsJson) ?: JsonNull)
        put("source_link", sourceLink)
        put("ranking", ranking)
        put("license", license)
        put("parent_id", parentId)
    }

    companion object {
        fun fromJson(json: JsonObject) = TextDetail(
            id = json.string("id").orEmpty(),
            pechaTextId = json.string("pecha_text_id"),
            title = json.string("title").orEmpty(),
            language = json.string("language").orEmpty(),
            type = json.string("type").orEmpty(),
            groupId = json.string("group_id").orEmpty(),
            summary = json.string("summary"),
            isPublished = json.bool("is_published") ?: false,
            createdDate = json.string("created_date").orEmpty(),
            updatedDate = json.string("updated_date").orEmpty(),
            publishedDate = json.string("published_date").orEmpty(),
            publishedBy = json.string("published_by").orEmpty(),
            categories = json.stringListOrNull("categories"),
            views = json.int("views"),
            likes = json.stringListOrNull("likes"),
            sourceLink = json.string("source_link"),
            ranking = json.int("ranking"),
            license = json.string("license"),
            parentId = json.string("parent_id"),
        )
    }
}

/** One reader page of a text. */
data class ReaderResponse(
    val textDetail: TextDetail,
    val content: Toc,
    val size: Int,
    val paginationDirection: String,
    val currentSegmentPosition: Int,
    /** Position of the page's last segment. Null in responses cached before it existed; [hasNextPage] then falls back to the page's first position. */
    val lastSegmentPosition: Int? = null,
    val totalSegments: Int,
    /**
     * True when something optional (the library's yigchung marks) did not
     * load. Stored with the page, so a saved partial page opens at once and is
     * refreshed in the background while online.
     */
    val isPartial: Boolean = false,
) {
    /** Whether segments exist after this page. Measured from its last segment, so the page that reaches the end does not ask for one more. */
    val hasNextPage: Boolean get() = (lastSegmentPosition ?: currentSegmentPosition) < totalSegments

    fun toJson(): JsonObject = buildJsonObject {
        put("text_detail", textDetail.toJson())
        put("content", content.toJson())
        put("size", size)
        put("pagination_direction", paginationDirection)
        put("current_segment_position", currentSegmentPosition)
        lastSegmentPosition?.let { put("last_segment_position", it) }
        put("total_segments", totalSegments)
        if (isPartial) put("is_partial", true)
    }

    companion object {
        fun fromJson(json: JsonObject) = ReaderResponse(
            textDetail = TextDetail.fromJson(json.obj("text_detail") ?: JsonObject(emptyMap())),
            content = Toc.fromJson(json.obj("content") ?: JsonObject(emptyMap())),
            size = json.int("size") ?: 0,
            paginationDirection = json.string("pagination_direction").orEmpty(),
            currentSegmentPosition = json.int("current_segment_position") ?: 0,
            lastSegmentPosition = json.int("last_segment_position"),
            totalSegments = json.int("total_segments") ?: 0,
            isPartial = json.bool("is_partial") ?: false,
        )
    }
}

/**
 * Which page of a text to read; [key] is its identity, so a plan window
 * ([size] given) is a page of its own.
 */
data class TextDetailsParams(
    val textId: String,
    val contentId: String? = null,
    val versionId: String? = null,
    val segmentId: String? = null,
    val direction: String? = null,
    val language: String? = null,
    val size: Int? = null,
) {
    val key: String
        get() = listOf(textId, contentId, versionId, segmentId, direction, language, size?.toString()).joinToString("_") { it.orEmpty() }
}

/**
 * A heading of a text's table of contents, placed on the reader's verses:
 * it opens at the verse numbered [number] ([segmentId], this text's own
 * id) and holds every verse up to [endNumber]. [depth] is 0 for a
 * top-level heading. [opensText] when no verse comes before it.
 */
data class TextOutlineSection(
    val id: String,
    val parentId: String? = null,
    val depth: Int,
    /** Titles by language code; a library edition holds only its own. */
    val titles: Map<String, String>,
    val segmentId: String,
    val number: Int,
    val endNumber: Int,
    val opensText: Boolean = false,
) {
    /** The title in [language], else null. */
    fun titleIn(language: String): String? = titles.titleIn(language)

    /** The title in [language], else in any language, else null. */
    fun titleFor(language: String): String? = titleIn(language) ?: titles.values.firstOrNull { it.isNotEmpty() }

    fun holds(verseNumber: Int): Boolean = verseNumber in number..endNumber
}

/** A text's whole table of contents, in reading order, before any of its pages load. [language] is the text's own, the one its titles are in. */
data class TextOutline(val language: String, val sections: List<TextOutlineSection>) {
    val isEmpty: Boolean get() = sections.isEmpty()

    companion object {
        val EMPTY = TextOutline("", emptyList())
    }
}
