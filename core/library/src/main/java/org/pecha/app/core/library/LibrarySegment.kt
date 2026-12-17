package org.pecha.app.core.library

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.int
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * Segments, alignments and yigchung marks of the library API. Ported from
 * Flutter `library/data/models/` (`library_segment.dart`,
 * `library_alignment.dart`, `library_yigchung.dart`) (WeBuddhist-app 19a2d0e2a).
 */

/** Code-point span of one line inside an edition's content; [end] is exclusive. */
data class LibraryLineSpan(val start: Int, val end: Int) {
    companion object {
        val EMPTY = LibraryLineSpan(0, 0)

        fun fromJson(json: JsonObject) = LibraryLineSpan(
            start = json.int("start") ?: 0,
            end = json.int("end") ?: 0,
        )
    }
}

/** A segment; related ones also carry [editionId] and [textId]. Equal by [id]. */
class LibrarySegment(
    val id: String,
    val type: String,
    val reference: String,
    val lines: List<LibraryLineSpan>,
    val segmentationId: String? = null,
    val editionId: String? = null,
    val textId: String? = null,
) {
    val spanStart: Int? get() = lines.firstOrNull()?.start

    val spanEnd: Int? get() = lines.lastOrNull()?.end

    override fun equals(other: Any?) = other is LibrarySegment && other.id == id

    override fun hashCode() = id.hashCode()

    override fun toString() = "LibrarySegment($id)"

    companion object {
        /** Null without an `id`. */
        fun fromJson(json: JsonObject): LibrarySegment? {
            val id = json.nonBlank("id") ?: return null
            return LibrarySegment(
                id = id,
                type = json.string("type").orEmpty(),
                reference = json.text("reference").orEmpty(),
                lines = json.objects("lines").map(LibraryLineSpan::fromJson),
                segmentationId = json.string("segmentation_id"),
                editionId = json.string("edition_id"),
                textId = json.string("text_id"),
            )
        }
    }
}

data class LibrarySegmentPage(
    override val items: List<LibrarySegment>,
    override val hasMore: Boolean,
    val offset: Int,
    val limit: Int,
) : LibraryPage<LibrarySegment> {
    companion object {
        fun fromJson(json: JsonObject): LibrarySegmentPage =
            json.page(LibrarySegment::fromJson).let { LibrarySegmentPage(it.items, it.hasMore, it.offset, it.limit) }
    }
}

/** One pair of `/v2/editions/{source}/alignments/{target}`. */
data class LibraryAlignment(val source: LibrarySegment, val target: LibrarySegment) {
    companion object {
        /** Null unless both segments parse. */
        fun fromJson(json: JsonObject): LibraryAlignment? {
            val source = json.obj("source_segment")?.let(LibrarySegment::fromJson) ?: return null
            val target = json.obj("target_segment")?.let(LibrarySegment::fromJson) ?: return null
            return LibraryAlignment(source, target)
        }
    }
}

data class LibraryAlignmentPage(
    override val items: List<LibraryAlignment>,
    override val hasMore: Boolean,
    val offset: Int,
    val limit: Int,
) : LibraryPage<LibraryAlignment> {
    companion object {
        fun fromJson(json: JsonObject): LibraryAlignmentPage =
            json.page(LibraryAlignment::fromJson).let { LibraryAlignmentPage(it.items, it.hasMore, it.offset, it.limit) }
    }
}

/**
 * One entry of `GET /v2/editions/{id}/yigchungs`: a small-text run of the
 * edition's content; the span's end is exclusive.
 */
data class LibraryYigchung(
    val id: String,
    val editionId: String,
    val textId: String,
    val span: LibraryLineSpan,
) {
    companion object {
        fun fromJson(json: JsonObject) = LibraryYigchung(
            id = json.string("id").orEmpty(),
            editionId = json.string("edition_id").orEmpty(),
            textId = json.string("text_id").orEmpty(),
            span = json.obj("span")?.let(LibraryLineSpan::fromJson) ?: LibraryLineSpan.EMPTY,
        )
    }
}
