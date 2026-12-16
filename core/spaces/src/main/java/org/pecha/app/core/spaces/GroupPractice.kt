package org.pecha.app.core.spaces

import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.plans.Plan
import org.pecha.app.core.plans.PlanAuthor
import org.pecha.app.core.plans.parseCalendarDate

/*
 * A practice a space offers: an accumulation, a series, a chant book
 * (recitation collection) or a plan. Ported from Flutter
 * `group_profile/data/models/group_practice_model.dart` and
 * `domain/entities/group_practice.dart` (WeBuddhist-app d3a07e671).
 */

enum class GroupPracticeType { ACCUMULATOR, SERIES, COLLECTION, PLAN }

/** Every type but chant books: a space's Practices tab shows its chant books in a rail of their own, above the rest. */
val SPACE_FEED_PRACTICE_TYPES = listOf(GroupPracticeType.ACCUMULATOR, GroupPracticeType.SERIES, GroupPracticeType.PLAN)

/** A recording a space offers for one chant of its book. */
data class GroupRecitationCollectionItemAudio(val id: String, val title: String, val url: String)

data class GroupRecitationCollectionItem(
    val id: String,
    val textId: String,
    val title: String,
    val language: String,
    val type: String,
    val displayOrder: Int,
    /** The space's recordings for this chant, default voice first. */
    val audio: List<GroupRecitationCollectionItemAudio> = emptyList(),
)

data class GroupRecitationCollection(
    val id: String,
    val groupId: String,
    val name: String,
    val imageUrl: String? = null,
    val createdAt: Instant? = null,
    val itemCount: Int = 0,
    /** Chants with at least one recording; 0 when not sent. Feeds the chant book card's badge only. */
    val audioItemCount: Int = 0,
    /** Sorted by display order. */
    val items: List<GroupRecitationCollectionItem> = emptyList(),
) {
    val hasAudio get() = audioItemCount > 0
}

data class GroupPracticePlan(
    val id: String,
    val title: String,
    val description: String,
    val language: String,
    val difficultyLevel: String? = null,
    val imageUrl: String? = null,
    val totalDays: Int = 0,
    /** Day 1, a calendar day (sent as UTC midnight). */
    val startDate: LocalDate? = null,
    val seriesId: String? = null,
    val groupId: String? = null,
    val authorId: String? = null,
    val authorName: String? = null,
) {
    /** As a catalogue plan, to open with the plan screens. */
    fun toPlan() = Plan(
        id = id,
        title = title,
        description = description,
        language = language,
        difficultyLevel = difficultyLevel,
        coverImage = imageUrl?.ifEmpty { null }?.let(ResponsiveImage::uniform),
        totalDays = totalDays,
        author = if (authorId == null && authorName == null) null else PlanAuthor(id = authorId.orEmpty(), firstName = authorName.orEmpty()),
        startDate = startDate,
    )
}

data class GroupPractice(
    val type: GroupPracticeType,
    val practiceAt: Instant? = null,
    val isJoined: Boolean = false,
    val groupId: String? = null,
    val groupName: String? = null,
    val groupSlug: String? = null,
    val groupAvatarUrl: String? = null,
    val series: GroupProfileSeries? = null,
    val accumulator: GroupAccumulator? = null,
    val collection: GroupRecitationCollection? = null,
    val plan: GroupPracticePlan? = null,
)

data class GroupPracticesPage(val practices: List<GroupPractice>, val total: Int, val skip: Int, val limit: Int) {
    val hasMore get() = skip + practices.size < total
}

/** A practice from `/api/v2/spaces/practices` (after `v1KeysFromV2`) or a space's practices. Unknown types are series, as in Flutter. */
fun parseGroupPractice(json: JsonObject, language: String? = null) = GroupPractice(
    type = when (json.string("type").orEmpty().lowercase()) {
        "accumulator" -> GroupPracticeType.ACCUMULATOR
        "collection" -> GroupPracticeType.COLLECTION
        "plan" -> GroupPracticeType.PLAN
        else -> GroupPracticeType.SERIES
    },
    practiceAt = json.instant("practice_at"),
    isJoined = json.bool("is_joined") ?: false,
    groupId = json.string("group_id"),
    groupName = json.string("group_name"),
    groupSlug = json.string("group_slug"),
    groupAvatarUrl = json.string("group_avatar_url"),
    series = json.obj("series")?.let { parseGroupProfileSeries(it, language) },
    accumulator = json.obj("accumulator")?.let(::parseGroupAccumulator),
    collection = json.obj("collection")?.let(::parseGroupRecitationCollection),
    plan = json.obj("plan")?.let(::parseGroupPracticePlan),
)

/** `{practices, total, skip, limit}`. */
fun parseGroupPracticesPage(json: JsonObject, language: String? = null) = GroupPracticesPage(
    practices = json.objects("practices").map { parseGroupPractice(it, language) },
    total = json.int("total") ?: 0,
    skip = json.int("skip") ?: 0,
    limit = json.int("limit") ?: 0,
)

fun parseGroupRecitationCollection(json: JsonObject): GroupRecitationCollection {
    val items = json.objects("items").map(::parseRecitationItem)
    return GroupRecitationCollection(
        id = json.string("id").orEmpty(),
        groupId = json.string("group_id").orEmpty(),
        name = json.string("name").orEmpty(),
        imageUrl = json.string("img_url"),
        createdAt = json.instant("created_at"),
        itemCount = json.int("item_count") ?: items.size,
        audioItemCount = json.int("audio_item_count") ?: 0,
        items = items.sortedBy { it.displayOrder },
    )
}

private fun parseRecitationItem(json: JsonObject) = GroupRecitationCollectionItem(
    id = json.string("id").orEmpty(),
    textId = json.string("text_id").orEmpty(),
    title = json.string("title").orEmpty(),
    language = json.string("language") ?: "en",
    type = json.string("type").orEmpty(),
    displayOrder = json.int("display_order") ?: 0,
    // In the order sent (the first is the default voice), keeping only those with an id and a playable link.
    audio = json.objects("audio").mapNotNull { row ->
        val id = row.string("id") ?: return@mapNotNull null
        val url = (row.string("asset_url") ?: row.string("url"))?.trim()?.ifEmpty { null } ?: return@mapNotNull null
        val reciter = row.string("reciter_name")?.trim().orEmpty()
        GroupRecitationCollectionItemAudio(id = id, title = reciter.ifEmpty { row.string("title")?.trim().orEmpty() }, url = url)
    },
)

private fun parseGroupPracticePlan(json: JsonObject): GroupPracticePlan {
    val author = json.obj("author")
    val authorName = "${author?.string("firstname").orEmpty()} ${author?.string("lastname").orEmpty()}".trim()
    return GroupPracticePlan(
        id = json.string("id").orEmpty(),
        title = json.string("title").orEmpty(),
        description = json.string("description").orEmpty(),
        language = json.string("language") ?: "en",
        difficultyLevel = json.string("difficulty_level"),
        imageUrl = json.string("image_url"),
        totalDays = json.int("total_days") ?: 0,
        startDate = parseCalendarDate(json.string("start_date")),
        seriesId = json.string("series_id"),
        groupId = json.string("group_id"),
        authorId = author?.string("id"),
        authorName = authorName.ifEmpty { null },
    )
}
