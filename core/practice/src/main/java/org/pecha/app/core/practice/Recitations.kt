package org.pecha.app.core.practice

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * The chant catalogue. Ported from Flutter `recitation/data/models/`
 * (`recitation_model.dart`, `recitations_page_response.dart`,
 * `my_recitation_list_collection_model.dart`) (WeBuddhist-app d3a07e671).
 * The catalogue is served by the library API; its remote comes with the
 * library data (C.5).
 */

/** A chant in the catalogue; [textId] is its edition id, the id the rest of the app stores. */
data class Recitation(
    val textId: String,
    val title: String,
    val imageUrl: String? = null,
    val firstSegment: RecitationFirstSegment? = null,
    val language: String? = null,
    val displayOrder: Int? = null,
) {
    /** The stored form, as Flutter's `toJson`. */
    fun toJson(): JsonObject = buildJsonObject {
        put("text_id", textId)
        put("title", title)
        imageUrl?.let { put("image_url", it) }
        firstSegment?.let { s -> put("first_segment", buildJsonObject { put("id", s.id); put("content", s.content) }) }
        put("language", language)
        displayOrder?.let { put("display_order", it) }
    }

    companion object {
        /** Null without a `text_id`: there is nothing to open. */
        fun fromJson(json: JsonObject): Recitation? {
            val textId = json.string("text_id")?.ifEmpty { null } ?: return null
            return Recitation(
                textId = textId,
                title = json.string("title").orEmpty(),
                imageUrl = json.string("image_url"),
                firstSegment = json.obj("first_segment")?.let { s ->
                    s.string("id")?.let { RecitationFirstSegment(it, s.string("content").orEmpty()) }
                },
                language = json.string("language"),
                displayOrder = json.int("display_order"),
            )
        }
    }
}

/** One of the user's chant books, listed above the chants. */
data class RecitationListCollection(
    val collectionId: String,
    val name: String,
    val type: String = "RECITATION_COLLECTION",
    val imageUrl: String? = null,
    val itemCount: Int = 0,
) {
    companion object {
        fun fromJson(json: JsonObject) = RecitationListCollection(
            collectionId = json.string("collection_id").orEmpty(),
            name = json.string("name").orEmpty(),
            type = json.string("type") ?: "RECITATION_COLLECTION",
            imageUrl = json.string("image_url"),
            itemCount = json.int("item_count") ?: 0,
        )
    }
}

data class RecitationsPage(
    val recitations: List<Recitation>,
    val collections: List<RecitationListCollection> = emptyList(),
    val skip: Int = 0,
    val limit: Int = recitations.size,
    val total: Int = recitations.size,
    /** Where the next page starts; past `skip + recitations.size` when the source dropped items it cannot list. */
    val nextSkip: Int = skip + recitations.size,
) {
    val hasMore: Boolean get() = nextSkip < total

    companion object {
        /** Unreadable chants are dropped. */
        fun fromJson(json: JsonObject): RecitationsPage {
            val rows = json.objects("recitations")
            val skip = json.int("skip") ?: 0
            val recitations = rows.mapNotNull(Recitation::fromJson)
            return RecitationsPage(
                recitations = recitations,
                collections = json.objects("collections").map(RecitationListCollection::fromJson),
                skip = skip,
                limit = json.int("limit") ?: rows.size,
                total = json.int("total") ?: rows.size,
                nextSkip = json.int("next_skip") ?: (skip + recitations.size),
            )
        }
    }
}

/** A chant catalogue query. */
data class RecitationsQuery(
    val language: String? = null,
    val search: String? = null,
    val skip: Int? = null,
    val limit: Int? = null,
    val includeCollections: Boolean = false,
    /** Past the HTTP cache, so a revalidation reaches the server. */
    val noCache: Boolean = false,
)

/** The chant catalogue's source: the library API (C.5). Flutter `RecitationsRemoteDatasource`. */
interface RecitationsRemote {
    suspend fun fetchRecitationsPage(query: RecitationsQuery): RecitationsPage

    /** Extra cache key params telling stored lists apart when the source filters them (the user's traditions); empty when everyone gets one catalogue. */
    val cacheKeyParams: List<String> get() = emptyList()
}
