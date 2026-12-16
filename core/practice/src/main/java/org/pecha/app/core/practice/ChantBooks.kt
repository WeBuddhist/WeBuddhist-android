package org.pecha.app.core.practice

import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.double
import org.pecha.app.core.json.image
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage

/*
 * Chant books (recitation collections) on v2 `/chant-collections`, which
 * serves personal and space books alike: a space book carries `space_id`
 * and a status. Ported from Flutter `practice/data/models/
 * my_recitation_collection_models.dart` and `chant_book_owner.dart`
 * (WeBuddhist-app d3a07e671), without the `Model` suffix.
 */

/** Who can see a chant book (`RecitationCollectionStatus`). */
enum class ChantBookStatus(val wire: String) {
    /** Only the space's admins. */
    DRAFT("DRAFT"),

    /** The space's members; for a personal book, only its owner. */
    PRIVATE("PRIVATE"),

    /** Everyone; others can import it. */
    PUBLIC("PUBLIC"),
    ;

    companion object {
        /** Null when missing or unknown. */
        fun of(value: String?): ChantBookStatus? = value?.trim()?.uppercase()?.let { v -> entries.firstOrNull { it.wire == v } }
    }
}

/** Who owns a chant book. Only create and list take it; every other call finds it from the book's id. */
sealed interface ChantBookOwner {
    /** `owner_type` in bodies and queries. */
    val ownerType: String

    /** `owner_id` in queries: `me`, or the space id. */
    val ownerId: String

    /** The signed-in user. */
    data object Me : ChantBookOwner {
        override val ownerType = "user"
        override val ownerId = "me"
    }

    data class Space(val spaceId: String) : ChantBookOwner {
        override val ownerType get() = "space"
        override val ownerId get() = spaceId
    }
}

/** Which of the user's books the list returns. */
enum class RecitationCollectionScope {
    /** The user's own (the server default). */
    OWN,

    /** Own plus imported (`include=imports`). */
    WITH_IMPORTS,
}

private fun spaceIdOf(json: JsonObject): String? = json.nonBlank("space_id") ?: json.nonBlank("group_id")

private fun nameOf(owner: JsonObject?): String? = owner?.nonBlank("name")

/** The source's owner for an import (`reference.owner`), else `owner`. */
private fun ownerNameOf(json: JsonObject): String? = nameOf(json.obj("reference")?.obj("owner")) ?: nameOf(json.obj("owner"))

/** A book in a list, or as create and update answer it. */
data class MyRecitationCollection(
    val id: String,
    val name: String,
    /** Empty means no cover. */
    val imgUrl: String? = null,
    val itemCount: Int = 0,
    /** Chants with at least one recording; 0 until the backend sends it. */
    val audioItemCount: Int = 0,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    /** Who made it, for an import or someone else's public book; null for the user's own. */
    val ownerName: String? = null,
    /** Imported by reference. */
    val isImported: Boolean = false,
    /** The owning space; null for a personal book. */
    val spaceId: String? = null,
    val status: ChantBookStatus? = null,
) {
    val hasAudio: Boolean get() = audioItemCount > 0

    val isSpaceBook: Boolean get() = spaceId != null

    companion object {
        fun fromJson(json: JsonObject) = MyRecitationCollection(
            id = json.string("id") ?: json.string("collection_id").orEmpty(),
            name = json.string("name").orEmpty(),
            imgUrl = json.string("img_url"),
            itemCount = json.int("item_count") ?: 0,
            audioItemCount = json.int("audio_item_count") ?: 0,
            createdAt = json.instant("created_at"),
            updatedAt = json.instant("updated_at"),
            ownerName = ownerNameOf(json),
            isImported = json["reference"] is JsonObject,
            spaceId = spaceIdOf(json),
            status = ChantBookStatus.of(json.string("status")),
        )
    }
}

data class MyRecitationCollectionsPage(
    val collections: List<MyRecitationCollection>,
    val skip: Int = 0,
    val limit: Int = collections.size,
    val total: Int = collections.size,
) {
    val hasMore: Boolean get() = skip + collections.size < total

    companion object {
        fun fromJson(json: JsonObject): MyRecitationCollectionsPage {
            val rows = json.objects("collections")
            return MyRecitationCollectionsPage(
                collections = rows.map(MyRecitationCollection::fromJson),
                skip = json.int("skip") ?: 0,
                limit = json.int("limit") ?: rows.size,
                total = json.int("total") ?: rows.size,
            )
        }
    }
}

/**
 * One recording of a chant: a personal book's `ItemAudioDTO`, or a space
 * book's `GroupAssetDTO` (`asset_url`, already in order).
 */
data class MyRecitationCollectionItemAudio(
    val id: String,
    val title: String,
    val url: String,
    val durationMs: Int? = null,
    val displayOrder: Int = 0,
    /** Not sent yet (backend Q3). */
    val reciterName: String? = null,
    /** Not sent yet (backend Q3). */
    val imageUrl: String? = null,
) {
    companion object {
        /** [position] is the row's place in the list: the order when no `display_order` is sent. */
        fun fromJson(json: JsonObject, position: Int = 0) = MyRecitationCollectionItemAudio(
            id = json.string("id").orEmpty(),
            title = json.string("title")?.trim().orEmpty(),
            url = json.string("url") ?: json.string("asset_url").orEmpty(),
            durationMs = json.int("duration_ms"),
            displayOrder = json.int("display_order") ?: position,
            reciterName = json.nonBlank("reciter_name"),
            imageUrl = json.nonBlank("image_url"),
        )
    }
}

/** A chant in a book. */
data class MyRecitationCollectionItem(
    /** The collection item's id (not the text's). */
    val id: String,
    val textId: String,
    val title: String? = null,
    val language: String? = null,
    val type: String? = null,
    /** Fractional and unique within the book. */
    val displayOrder: Double = 0.0,
    /** Playable recordings in order; the first is the chant's default voice. */
    val audio: List<MyRecitationCollectionItemAudio> = emptyList(),
) {
    val hasAudio: Boolean get() = audio.isNotEmpty()

    /** v2 sends only the edition id; the name and language come from the library. */
    val needsText: Boolean get() = title.isNullOrBlank()

    fun withText(title: String?, language: String?) = copy(title = title, language = language)

    companion object {
        fun fromJson(json: JsonObject) = MyRecitationCollectionItem(
            id = json.string("id") ?: json.string("chant_id").orEmpty(),
            textId = json.string("text_id").orEmpty(),
            title = json.string("title"),
            language = json.string("language"),
            type = json.string("type"),
            displayOrder = json.double("display_order") ?: 0.0,
            audio = audioOf(json),
        )

        /** Recordings without a playable URL are dropped; the rest sorted by display order. */
        private fun audioOf(json: JsonObject): List<MyRecitationCollectionItemAudio> {
            val rows = (json["audio"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            return rows.mapIndexed { i, row -> MyRecitationCollectionItemAudio.fromJson(row, position = i) }
                .filter { it.url.isNotBlank() }
                .sortedBy { it.displayOrder }
        }
    }
}

/** A book with its chants (`GET /chant-collections/{id}`). */
data class MyRecitationCollectionDetail(
    val id: String,
    val name: String,
    val imgUrl: String? = null,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
    /** By display order. */
    val items: List<MyRecitationCollectionItem> = emptyList(),
    val ownerName: String? = null,
    /** Imported by reference: someone else's, so it cannot be renamed, edited or deleted here. */
    val isImported: Boolean = false,
    /** The API named an owner, which it does only for a caller who does not own the book. */
    val hasOwner: Boolean = false,
    val spaceId: String? = null,
    val status: ChantBookStatus? = null,
) {
    val isSpaceBook: Boolean get() = spaceId != null

    /** The user's own book: the only kind they may rename, give a cover, add to, reorder and delete as theirs. */
    val isOwn: Boolean get() = !isSpaceBook && !isImported && !hasOwner

    val owner: ChantBookOwner get() = spaceId?.let(ChantBookOwner::Space) ?: ChantBookOwner.Me

    fun withItems(items: List<MyRecitationCollectionItem>) = copy(items = items)

    companion object {
        fun fromJson(json: JsonObject) = MyRecitationCollectionDetail(
            id = json.string("id") ?: json.string("collection_id").orEmpty(),
            name = json.string("name").orEmpty(),
            imgUrl = json.string("img_url"),
            createdAt = json.instant("created_at"),
            updatedAt = json.instant("updated_at"),
            items = json.objects("items").map(MyRecitationCollectionItem::fromJson).sortedBy { it.displayOrder },
            ownerName = ownerNameOf(json),
            isImported = json["reference"] is JsonObject,
            hasOwner = json["owner"] is JsonObject,
            spaceId = spaceIdOf(json),
            status = ChantBookStatus.of(json.string("status")),
        )
    }
}

/** `POST .../items`. */
data class AddedCollectionItems(val collectionId: String, val addedCount: Int, val items: List<MyRecitationCollectionItem> = emptyList()) {
    companion object {
        fun fromJson(json: JsonObject) = AddedCollectionItems(
            collectionId = json.string("collection_id").orEmpty(),
            addedCount = json.int("added_count") ?: 0,
            items = json.objects("items").map(MyRecitationCollectionItem::fromJson),
        )
    }
}

/** `POST /chant-collections/images`: pass [key] as `img_url`. */
data class CollectionImageUpload(val key: String, val image: ResponsiveImage? = null, val path: String? = null) {
    /** Best URL for a preview right after upload. */
    val displayUrl: String? get() = image?.let { it.medium ?: it.original ?: it.thumbnail }

    companion object {
        fun fromJson(json: JsonObject) = CollectionImageUpload(
            key = json.string("key").orEmpty(),
            image = json.image("image"),
            path = json.string("path"),
        )
    }
}

/** Today's completed chant ids (`GET .../completions`), trimmed, blanks dropped. */
internal fun completedChantIdsOf(json: JsonObject): Set<String> =
    (json["completed_chant_ids"] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.ifEmpty { null } }
        .toSet()

/** `GET .../completions/days` `day_count`. */
internal fun completionDayCountOf(json: JsonObject): Int = json.int("day_count") ?: 0

// Request bodies

/** `PATCH /chant-collections/{id}`: only what is sent changes; an empty [imgUrl] keeps the cover. */
data class UpdateCollectionRequest(val name: String? = null, val imgUrl: String? = null, val status: ChantBookStatus? = null) {
    fun toJson(): JsonObject = buildJsonObject {
        name?.let { put("name", it) }
        imgUrl?.ifEmpty { null }?.let { put("img_url", it) }
        status?.let { put("status", it.wire) }
    }
}

/** A space book takes at most this many recordings per chant. */
const val MAX_RECORDINGS_PER_CHANT = 10

internal fun stringsBody(key: String, values: List<String>) = buildJsonObject {
    put(key, buildJsonArray { values.forEach { add(JsonPrimitive(it)) } })
}
