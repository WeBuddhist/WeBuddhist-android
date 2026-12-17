package org.pecha.app.core.texts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * What the panels beside a verse show: its counts, translations and
 * commentaries. Ported from Flutter `texts/data/models/` (`segment_info.dart`,
 * `translation/`, `commentary/`) (WeBuddhist-app 19a2d0e2a).
 */

data class SegmentInfo(
    val segmentId: String,
    val textId: String,
    val translations: Int,
    /** The editions counted in [translations], when the source names them. */
    val translationEditionIds: List<String> = emptyList(),
    val relatedText: SegmentRelatedTextInfo,
    val resources: SegmentResourcesInfo,
    val videos: List<SegmentVideo>,
) {
    /** How many versions there are besides [editionId], the one being read. */
    fun versionsBesides(editionId: String?): Int = if (editionId in translationEditionIds) translations - 1 else translations

    companion object {
        /** Reads `{segment_info: {...}}` or the inner object itself. */
        fun fromJson(json: JsonObject): SegmentInfo {
            val info = json.obj("segment_info") ?: json
            return SegmentInfo(
                segmentId = info.string("segment_id").orEmpty(),
                textId = info.string("text_id").orEmpty(),
                translations = info.int("translations") ?: 0,
                relatedText = SegmentRelatedTextInfo.fromJson(info.obj("related_text") ?: JsonObject(emptyMap())),
                resources = SegmentResourcesInfo(sheets = info.obj("resources")?.int("sheets") ?: 0),
                videos = info.objects("videos").map(SegmentVideo::fromJson).sortedBy { it.displayOrder },
            )
        }
    }
}

data class SegmentRelatedTextInfo(
    val commentaries: Int,
    val rootText: Int,
    /** The open text is a commentary or a translation of one, so a Root text button applies even when [rootText] is zero. */
    val hasRootText: Boolean = false,
) {
    companion object {
        fun fromJson(json: JsonObject) = SegmentRelatedTextInfo(
            commentaries = json.int("commentaries") ?: 0,
            rootText = json.int("root_text") ?: 0,
        )
    }
}

data class SegmentResourcesInfo(val sheets: Int)

data class SegmentVideo(
    val id: String,
    val planId: String,
    val url: String,
    val videoId: String,
    val title: String,
    val displayOrder: Int,
) {
    val thumbnailUrl: String get() = "https://img.youtube.com/vi/$videoId/hqdefault.jpg"

    companion object {
        fun fromJson(json: JsonObject) = SegmentVideo(
            id = json.string("id").orEmpty(),
            planId = json.string("plan_id").orEmpty(),
            url = json.string("url").orEmpty(),
            videoId = json.string("video_id").orEmpty(),
            title = json.string("title").orEmpty(),
            displayOrder = json.int("display_order") ?: 0,
        )
    }
}

/** A verse with the title of its text, for a verse opened on its own (a plan's verse link). */
data class SegmentDetailWithText(val id: String, val content: String, val textTitle: String)

/** The verse a panel is about. */
data class ParentSegment(val segmentId: String, val content: String) {
    fun toJson(): JsonObject = buildJsonObject {
        put("segment_id", segmentId)
        put("content", content)
    }

    companion object {
        fun fromJson(json: JsonObject?) = ParentSegment(
            segmentId = json?.string("segment_id").orEmpty(),
            content = json?.string("content").orEmpty(),
        )
    }
}

// Translations

data class TranslationSegment(val id: String, val content: String) {
    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("content", content)
    }

    companion object {
        fun fromJson(json: JsonObject) = TranslationSegment(
            id = json.string("id") ?: json.string("segment_id").orEmpty(),
            content = json.string("content").orEmpty(),
        )
    }
}

data class SegmentTranslation(
    val textId: String,
    val title: String,
    val language: String,
    val segments: List<TranslationSegment>,
    /**
     * The edition this card shows, when the source knows it. The reader names
     * the versions it draws by edition id, so this is what tells the drawer
     * which card the reader is already showing.
     */
    val editionId: String? = null,
    val source: String? = null,
    val license: String? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("text_id", textId)
        put("edition_id", editionId)
        put("title", title)
        put("language", language)
        put("source_link", source)
        put("license", license)
        put("segments", JsonArray(segments.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject) = SegmentTranslation(
            textId = json.string("text_id").orEmpty(),
            editionId = json.string("edition_id"),
            title = json.string("title").orEmpty(),
            language = json.string("language").orEmpty(),
            source = json.string("source_link") ?: json.string("source"),
            license = json.string("license"),
            segments = json.objects("segments").map(TranslationSegment::fromJson),
        )
    }
}

data class SegmentTranslationResponse(
    val parentSegment: ParentSegment,
    val translations: List<SegmentTranslation>,
    val hasMore: Boolean = false,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("parent_segment", parentSegment.toJson())
        put("translations", JsonArray(translations.map { it.toJson() }))
        put("has_more", hasMore)
    }

    companion object {
        fun fromJson(json: JsonObject) = SegmentTranslationResponse(
            parentSegment = ParentSegment.fromJson(json.obj("parent_segment")),
            translations = json.objects("translations").map(SegmentTranslation::fromJson),
            hasMore = json.bool("has_more") ?: false,
        )
    }
}

// Commentaries

/** A commentary's verse aligned to the open one (Flutter `MappedSegmentDTO`). */
data class MappedSegment(val segmentId: String, val content: String) {
    fun toJson(): JsonObject = buildJsonObject {
        put("segment_id", segmentId)
        put("content", content)
    }

    companion object {
        fun fromJson(json: JsonObject) = MappedSegment(
            segmentId = json.string("segment_id").orEmpty(),
            content = json.string("content").orEmpty(),
        )
    }
}

data class SegmentCommentary(
    val textId: String,
    val title: String,
    val segments: List<MappedSegment>,
    val language: String,
    val count: Int,
    val source: String? = null,
    val license: String? = null,
    /** Editions that translate this commentary, shown under its card. */
    val translations: List<SegmentCommentary> = emptyList(),
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("text_id", textId)
        put("title", title)
        put("segments", JsonArray(segments.map { it.toJson() }))
        put("language", language)
        put("count", count)
        put("source", source)
        put("license", license)
        put("translations", JsonArray(translations.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject): SegmentCommentary = SegmentCommentary(
            textId = json.string("text_id").orEmpty(),
            title = json.string("title").orEmpty(),
            segments = json.objects("segments").map(MappedSegment::fromJson),
            language = json.string("language").orEmpty(),
            count = json.int("count") ?: 0,
            source = json.string("source"),
            license = json.string("license"),
            translations = json.objects("translations").map(::fromJson),
        )
    }
}

data class SegmentCommentaryResponse(val parentSegment: ParentSegment, val commentaries: List<SegmentCommentary>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("parent_segment", parentSegment.toJson())
        put("commentaries", JsonArray(commentaries.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject) = SegmentCommentaryResponse(
            parentSegment = ParentSegment.fromJson(json.obj("parent_segment")),
            commentaries = json.objects("commentaries").map(SegmentCommentary::fromJson),
        )
    }
}
