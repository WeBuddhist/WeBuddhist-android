package org.pecha.app.core.texts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.double
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * In-text search results. Ported from Flutter `texts/data/models/search/`
 * (WeBuddhist-app 19a2d0e2a).
 */

data class TextIndex(val textId: String, val language: String, val title: String, val publishedDate: String) {
    fun toJson(): JsonObject = buildJsonObject {
        put("text_id", textId)
        put("language", language)
        put("title", title)
        put("published_date", publishedDate)
    }

    companion object {
        fun fromJson(json: JsonObject?) = TextIndex(
            textId = json?.string("text_id").orEmpty(),
            language = json?.string("language").orEmpty(),
            title = json?.string("title").orEmpty(),
            publishedDate = json?.string("published_date").orEmpty(),
        )
    }
}

data class MultilingualSegmentMatch(val segmentId: String, val content: String, val relevanceScore: Double, val pechaSegmentId: String) {
    fun toJson(): JsonObject = buildJsonObject {
        put("segment_id", segmentId)
        put("content", content)
        put("relevance_score", relevanceScore)
        put("pecha_segment_id", pechaSegmentId)
    }

    companion object {
        fun fromJson(json: JsonObject) = MultilingualSegmentMatch(
            segmentId = json.string("segment_id").orEmpty(),
            content = json.string("content").orEmpty(),
            relevanceScore = json.double("relevance_score") ?: 0.0,
            pechaSegmentId = json.string("pecha_segment_id").orEmpty(),
        )
    }
}

data class MultilingualSourceResult(val text: TextIndex, val segmentMatches: List<MultilingualSegmentMatch>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("text", text.toJson())
        put("segment_matches", JsonArray(segmentMatches.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject) = MultilingualSourceResult(
            text = TextIndex.fromJson(json.obj("text")),
            segmentMatches = json.objects("segment_matches").map(MultilingualSegmentMatch::fromJson),
        )
    }
}

data class MultilingualSearchResponse(
    val query: String,
    val searchType: String,
    val sources: List<MultilingualSourceResult>,
    val skip: Int,
    val limit: Int,
    val total: Int,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("query", query)
        put("search_type", searchType)
        put("sources", JsonArray(sources.map { it.toJson() }))
        put("skip", skip)
        put("limit", limit)
        put("total", total)
    }

    companion object {
        fun fromJson(json: JsonObject) = MultilingualSearchResponse(
            query = json.string("query").orEmpty(),
            searchType = json.string("search_type").orEmpty(),
            sources = json.objects("sources").map(MultilingualSourceResult::fromJson),
            skip = json.int("skip") ?: 0,
            limit = json.int("limit") ?: 0,
            total = json.int("total") ?: 0,
        )
    }
}
