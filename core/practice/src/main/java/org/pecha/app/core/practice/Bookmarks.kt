package org.pecha.app.core.practice

import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage

/*
 * Bookmarks. Ported from Flutter `practice/data/models/bookmark_models.dart`,
 * `BookmarkType` from `bookmark_remote_datasource.dart`, and the pure rules
 * of `presentation/providers/bookmark_providers.dart` (`bookmarkTypeFromItem`,
 * `BookmarkTab`) (WeBuddhist-app d3a07e671). Checked against v1
 * `BookmarkDTO` and its nested `Bookmark*DTO`s, `BookmarksResponse`,
 * `BookmarkExistsResponse` and `CreateBookmarkRequest`.
 */

/** `GET /users/me/bookmarks/exists`. */
data class BookmarkExistsResult(val exists: Boolean, val id: String? = null) {
    companion object {
        fun fromJson(json: JsonObject) = BookmarkExistsResult(json.bool("exists") ?: false, json.string("id"))
    }
}

/** What can be bookmarked from the app (`POST /users/me/bookmarks` `type`). A plan cannot. */
enum class BookmarkType(val wire: String) {
    TEXT("TEXT"),
    VERSE("VERSE"),
    TIMER("TIMER"),
    ACCUMULATOR("ACCUMULATOR"),
    SERIES("SERIES"),
    GROUP_RECITATION_COLLECTION("GROUP_RECITATION_COLLECTION"),
    RECITATION_COLLECTION("RECITATION_COLLECTION"),
    GROUP_ACCUMULATOR("GROUP_ACCUMULATOR"),
}

/** Every kind the list can return. */
enum class BookmarkItemType(val wire: String) {
    TEXT("TEXT"),
    PLAN("PLAN"),
    SERIES("SERIES"),
    ACCUMULATOR("ACCUMULATOR"),
    TIMER("TIMER"),
    VERSE("VERSE"),
    GROUP_RECITATION_COLLECTION("GROUP_RECITATION_COLLECTION"),
    RECITATION_COLLECTION("RECITATION_COLLECTION"),
    GROUP_ACCUMULATOR("GROUP_ACCUMULATOR"),
    ;

    companion object {
        /** Exact match, as Flutter; null for a kind this build does not know. */
        fun fromWire(value: String?): BookmarkItemType? = entries.firstOrNull { it.wire == value }
    }
}

/** The create and check type for a listed kind; null for a plan, which has no bookmark toggle in the app. */
fun bookmarkTypeFromItem(type: BookmarkItemType): BookmarkType? = when (type) {
    BookmarkItemType.TEXT -> BookmarkType.TEXT
    BookmarkItemType.VERSE -> BookmarkType.VERSE
    BookmarkItemType.SERIES -> BookmarkType.SERIES
    BookmarkItemType.ACCUMULATOR -> BookmarkType.ACCUMULATOR
    BookmarkItemType.TIMER -> BookmarkType.TIMER
    BookmarkItemType.GROUP_RECITATION_COLLECTION -> BookmarkType.GROUP_RECITATION_COLLECTION
    BookmarkItemType.RECITATION_COLLECTION -> BookmarkType.RECITATION_COLLECTION
    BookmarkItemType.GROUP_ACCUMULATOR -> BookmarkType.GROUP_ACCUMULATOR
    BookmarkItemType.PLAN -> null
}

/** One saved bookmark, flattened from its kind's nested object. Flutter `BookmarkDTO`. */
data class Bookmark(
    /** The key for `DELETE /users/me/bookmarks/{id}`. */
    val id: String,
    val type: BookmarkItemType,
    /** The bookmarked thing's id (text, plan, series, timer…). */
    val sourceId: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val name: String? = null,
    /** Title from the nested object, preferred over [name]. */
    val nestedTitle: String? = null,
    /** A verse's text (`text.segment.content`). */
    val excerpt: String? = null,
    /** One cover or bead image URL. */
    val imageUrl: String? = null,
    /** Plan and series schedule window. */
    val startDate: Instant? = null,
    val endDate: Instant? = null,
    /** For opening the reader (`text.id`). */
    val textId: String? = null,
    val timerDurationMs: Int? = null,
    /** A group collection's or group accumulation's space: every group-collection endpoint needs it. */
    val groupId: String? = null,
    /** Chants in a collection. */
    val itemCount: Int? = null,
    /** The row came without its nested object: the content was deleted after it was saved. */
    val isOrphaned: Boolean = false,
) {
    val isText: Boolean get() = type == BookmarkItemType.TEXT || type == BookmarkItemType.VERSE

    /**
     * The nested title, else [name], else a word for the kind. The words are
     * English, as Flutter hard-codes them; the bookmarks screen may swap them
     * for ARB strings.
     */
    val displayTitle: String
        get() {
            (nestedTitle ?: name)?.trim()?.ifEmpty { null }?.let { return it }
            return when (type) {
                BookmarkItemType.TIMER -> "Timer"
                BookmarkItemType.TEXT, BookmarkItemType.VERSE -> "Untitled text"
                BookmarkItemType.PLAN -> "Plan"
                BookmarkItemType.SERIES -> "Series"
                BookmarkItemType.ACCUMULATOR -> "Mala"
                BookmarkItemType.GROUP_RECITATION_COLLECTION, BookmarkItemType.RECITATION_COLLECTION -> "Chant collection"
                BookmarkItemType.GROUP_ACCUMULATOR -> "Group accumulation"
            }
        }

    /** Whether it can still be opened: no plan; no orphaned collection or group accumulation; a group collection needs its space. */
    val isOpenable: Boolean
        get() = when (type) {
            BookmarkItemType.PLAN -> false
            BookmarkItemType.GROUP_RECITATION_COLLECTION -> !isOrphaned && !groupId.isNullOrEmpty()
            BookmarkItemType.RECITATION_COLLECTION, BookmarkItemType.GROUP_ACCUMULATOR -> !isOrphaned
            else -> true
        }

    val leadingImage: ResponsiveImage? get() = imageUrl?.ifEmpty { null }?.let(ResponsiveImage::uniform)

    /** A mala shows as a round bead; the rest as a rounded square. */
    val isRoundLeading: Boolean get() = type == BookmarkItemType.ACCUMULATOR

    companion object {
        /** Null without an id, source id, creation date or a known kind, so one bad row cannot break the list. */
        fun fromJson(json: JsonObject): Bookmark? {
            val type = BookmarkItemType.fromWire(json.string("type")) ?: return null
            val id = json.string("id") ?: return null
            val sourceId = json.string("source_id") ?: return null
            val createdAt = json.instant("created_at") ?: return null

            val text = json.obj("text")
            val plan = json.obj("plan")
            val series = json.obj("series")
            val accumulator = json.obj("accumulator")
            val timer = json.obj("timer")
            val groupCollection = json.obj("group_recitation_collection")
            val recitationCollection = json.obj("recitation_collection")
            // Title, image and count read from either collection kind; the
            // group id only from a group one, so a personal row never gets one.
            val collection = groupCollection ?: recitationCollection
            val groupAccumulator = json.obj("group_accumulator")
            val window = plan ?: series

            return Bookmark(
                id = id,
                type = type,
                sourceId = sourceId,
                name = json.string("name"),
                createdAt = createdAt,
                updatedAt = json.instant("updated_at") ?: createdAt,
                nestedTitle = text?.string("title")
                    ?: plan?.obj("metadata")?.string("title")
                    ?: series?.let(::seriesTitle)
                    ?: accumulator?.string("title")
                    ?: timer?.string("title")
                    ?: collection?.string("title")
                    ?: collection?.string("name")
                    ?: groupAccumulator?.string("title"),
                excerpt = text?.obj("segment")?.string("content"),
                // Group collections send `image` / `image_url`, personal ones `img_url`.
                imageUrl = plan?.string("image")
                    ?: series?.string("image")
                    ?: accumulator?.string("image")
                    ?: collection?.let(::coverImageOf)?.displayUrl
                    ?: collection?.string("img_url")
                    ?: groupAccumulator?.let(::coverImageOf)?.displayUrl,
                startDate = window?.instant("start_date"),
                endDate = window?.instant("end_date"),
                textId = text?.string("id"),
                timerDurationMs = timer?.int("duration"),
                groupId = groupCollection?.string("group_id") ?: groupAccumulator?.string("group_id"),
                itemCount = collection?.int("item_count"),
                isOrphaned = (type == BookmarkItemType.GROUP_RECITATION_COLLECTION && groupCollection == null) ||
                    (type == BookmarkItemType.RECITATION_COLLECTION && recitationCollection == null) ||
                    (type == BookmarkItemType.GROUP_ACCUMULATOR && groupAccumulator == null),
            )
        }

        /** Series metadata is one object or a list per language; Flutter takes the first. */
        private fun seriesTitle(series: JsonObject): String? = when (val meta = series["metadata"]) {
            is JsonObject -> meta.string("title")
            is JsonArray -> (meta.firstOrNull() as? JsonObject)?.string("title")
            else -> null
        }
    }
}

/** `{bookmarks, total, skip, limit}`. Rows that cannot be read are dropped. */
data class BookmarksPage(val bookmarks: List<Bookmark>, val total: Int = 0, val skip: Int = 0, val limit: Int = 0) {
    companion object {
        fun fromJson(json: JsonObject): BookmarksPage {
            val rows = json.objects("bookmarks")
            return BookmarksPage(
                bookmarks = rows.mapNotNull(Bookmark::fromJson),
                total = json.int("total") ?: rows.size,
                skip = json.int("skip") ?: 0,
                limit = json.int("limit") ?: rows.size,
            )
        }
    }
}

/** The bookmarks screen's tabs; the screen filters one combined list. */
enum class BookmarkTab {
    ALL,
    PLANS,
    CHANTS,
    MALA,
    GROUP_ACCUMULATION,
    TIMERS,
    TEXTS,
    ;

    /** Plans holds plans and series; chants both collection kinds; texts texts and verses. */
    fun matches(bookmark: Bookmark): Boolean = when (this) {
        ALL -> true
        PLANS -> bookmark.type == BookmarkItemType.PLAN || bookmark.type == BookmarkItemType.SERIES
        CHANTS -> bookmark.type == BookmarkItemType.GROUP_RECITATION_COLLECTION || bookmark.type == BookmarkItemType.RECITATION_COLLECTION
        MALA -> bookmark.type == BookmarkItemType.ACCUMULATOR
        GROUP_ACCUMULATION -> bookmark.type == BookmarkItemType.GROUP_ACCUMULATOR
        TIMERS -> bookmark.type == BookmarkItemType.TIMER
        TEXTS -> bookmark.isText
    }

    companion object {
        /** [ALL] always; another tab only when it holds something. */
        fun visibleTabs(bookmarks: List<Bookmark>): List<BookmarkTab> =
            entries.filter { it == ALL || bookmarks.any(it::matches) }
    }
}
