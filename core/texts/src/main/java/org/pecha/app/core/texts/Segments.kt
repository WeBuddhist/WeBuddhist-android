package org.pecha.app.core.texts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * The reader's segments and sections, as served and as the screen cache
 * stores them (`toJson` / `fromJson` round-trip). Ported from Flutter
 * `texts/data/models/` (`segment.dart`, `segment_type.dart`, `section.dart`,
 * `translation.dart`, `text/toc.dart`) (WeBuddhist-app 19a2d0e2a).
 */

/** The library's segment `type`; [UNKNOWN] for values the app has not met. */
enum class SegmentType(val apiName: String) {
    FRONT_MATTER("front_matter"),
    BACK_MATTER("back_matter"),
    TITLE("title"),
    VERSE("verse"),
    PARAGRAPH("paragraph"),
    TOP_SEGMENT("top_segment"),
    UNKNOWN(""),
    ;

    companion object {
        fun fromApi(name: String?): SegmentType = entries.firstOrNull { it != UNKNOWN && it.apiName == name } ?: UNKNOWN
    }
}

data class Translation(val textId: String, val content: String, val language: String) {
    fun toJson(): JsonObject = buildJsonObject {
        put("text_id", textId)
        put("content", content)
        put("language", language)
    }

    companion object {
        fun fromJson(json: JsonObject) = Translation(
            textId = json.string("text_id").orEmpty(),
            content = json.string("content").orEmpty(),
            language = json.string("language").orEmpty(),
        )
    }
}

data class Segment(
    val segmentId: String,
    val segmentNumber: Int,
    val content: String? = null,
    val translation: Translation? = null,
    /** The edition's own label for this segment, e.g. `1-12` or `I-1`. */
    val reference: String? = null,
    /** What kind of segment this is; the reader styles some kinds differently. */
    val type: SegmentType = SegmentType.UNKNOWN,
    /** Ids of this same line in the text's other languages, from `mappings`. Lets a live position published against one language land here. */
    val mappedSegmentIds: List<String> = emptyList(),
) {
    /** What the reader shows beside the segment. */
    val displayNumber: String
        get() = reference?.trim()?.takeIf { it.isNotEmpty() } ?: segmentNumber.toString()

    fun toJson(): JsonObject = buildJsonObject {
        put("segment_id", segmentId)
        put("segment_number", segmentNumber)
        put("content", content.orEmpty())
        put("translation", translation?.toJson() ?: kotlinx.serialization.json.JsonNull)
        reference?.let { put("reference", it) }
        if (type != SegmentType.UNKNOWN) put("type", type.apiName)
        if (mappedSegmentIds.isNotEmpty()) put("mappings", stringsJson(mappedSegmentIds))
    }

    companion object {
        fun fromJson(json: JsonObject) = Segment(
            segmentId = json.string("segment_id").orEmpty(),
            segmentNumber = json.int("segment_number") ?: 0,
            content = json.string("content"),
            reference = json.string("reference"),
            type = SegmentType.fromApi(json.string("type")),
            translation = json.obj("translation")?.let(Translation::fromJson),
            mappedSegmentIds = parseMappedSegmentIds(json["mappings"]),
        )

        /** Collects every segment id in a `mappings` value, whatever its shape: `{lang: id}`, `{lang: {id, ...}}`, `[{segment_id, ...}]` or `[id]`. */
        fun parseMappedSegmentIds(raw: JsonElement?): List<String> {
            val ids = LinkedHashSet<String>()
            fun collect(node: JsonElement?) {
                when (node) {
                    is JsonPrimitive -> if (node.isString && node.content.isNotEmpty()) ids += node.content
                    is JsonArray -> node.forEach(::collect)
                    is JsonObject -> {
                        val id = (node["segment_id"] ?: node["id"]) as? JsonPrimitive
                        if (id != null && id.isString) collect(id) else node.values.forEach(::collect)
                    }
                    else -> Unit
                }
            }
            collect(raw)
            return ids.toList()
        }
    }
}

data class Section(
    val id: String,
    val title: String? = null,
    /** [title] in every language the table of contents has it in, by code. */
    val titles: Map<String, String> = emptyMap(),
    val sectionNumber: Int,
    val parentId: String? = null,
    val segments: List<Segment>,
    val sections: List<Section> = emptyList(),
    val createdDate: String? = null,
    val updatedDate: String? = null,
    val publishedDate: String? = null,
) {
    /** The title in [language], if the table of contents has one. */
    fun titleIn(language: String): String? = titles.titleIn(language)

    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("title", title)
        if (titles.isNotEmpty()) put("titles", mapJson(titles))
        put("section_number", sectionNumber)
        put("parent_id", parentId)
        put("segments", JsonArray(segments.map { it.toJson() }))
        put("sections", JsonArray(sections.map { it.toJson() }))
        put("created_date", createdDate)
        put("updated_date", updatedDate)
        put("published_date", publishedDate)
    }

    companion object {
        fun fromJson(json: JsonObject): Section = Section(
            id = json.string("id").orEmpty(),
            title = json.string("title"),
            titles = json.stringMap("titles"),
            // A number, or a number sent as text.
            sectionNumber = json.int("section_number") ?: json.string("section_number")?.toIntOrNull() ?: 0,
            parentId = json.string("parent_id"),
            segments = json.objects("segments").map(Segment::fromJson),
            sections = json.objects("sections").map(::fromJson),
            createdDate = json.string("created_date"),
            updatedDate = json.string("updated_date"),
            publishedDate = json.string("published_date"),
        )
    }
}

data class Toc(val id: String, val textId: String, val sections: List<Section>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("text_id", textId)
        put("sections", JsonArray(sections.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject) = Toc(
            id = json.string("id").orEmpty(),
            textId = json.string("text_id").orEmpty(),
            sections = json.objects("sections").map(Section::fromJson),
        )
    }
}
