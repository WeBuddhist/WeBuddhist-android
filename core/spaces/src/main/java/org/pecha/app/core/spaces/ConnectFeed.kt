package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * The Connect feed: posts and events from `/author/groups/feeds`, with
 * practices from `/api/v2/spaces/practices` merged in. Ported from Flutter
 * `connect/data/models/connect_feed_model.dart` and
 * `domain/entities/connect_feed_item.dart` (WeBuddhist-app d3a07e671);
 * checked against v1 `AuthorGroupFeedItemDTO`.
 */

enum class ConnectFeedItemType { POST, EVENT, PRACTICE }

data class ConnectFeedItem(
    val type: ConnectFeedItemType,
    val feedAt: Instant? = null,
    val isJoined: Boolean = false,
    val groupId: String,
    val groupName: String,
    val groupSlug: String? = null,
    val groupAvatarUrl: String? = null,
    val post: ConnectPost? = null,
    val event: GroupEvent? = null,
    val practice: GroupPractice? = null,
) {
    /** The date the feed orders by: when it entered the feed, else when its content happened. */
    val sortDate: Instant?
        get() = when (type) {
            ConnectFeedItemType.POST -> feedAt ?: post?.publishedAt ?: post?.createdAt
            ConnectFeedItemType.EVENT -> feedAt ?: event?.startDate
            ConnectFeedItemType.PRACTICE -> feedAt ?: practice?.practiceAt
        }

    /** One key per piece of content, so a merged feed shows it once. */
    val dedupeKey: String
        get() = when (type) {
            ConnectFeedItemType.POST -> "post:${post?.id}"
            ConnectFeedItemType.EVENT -> "event:${event?.id}"
            ConnectFeedItemType.PRACTICE -> "practice:${practiceId()}"
        }

    private fun practiceId(): String {
        val item = practice ?: return ""
        return when (item.type) {
            GroupPracticeType.SERIES -> item.series?.id
            GroupPracticeType.ACCUMULATOR -> item.accumulator?.id
            GroupPracticeType.COLLECTION -> item.collection?.id
            GroupPracticeType.PLAN -> item.plan?.id
        }.orEmpty()
    }

    companion object {
        fun fromPractice(practice: GroupPractice) = ConnectFeedItem(
            type = ConnectFeedItemType.PRACTICE,
            feedAt = practice.practiceAt,
            isJoined = practice.isJoined,
            groupId = practice.groupId.orEmpty(),
            groupName = practice.groupName.orEmpty(),
            groupAvatarUrl = practice.groupAvatarUrl,
            practice = practice,
        )
    }
}

data class ConnectFeedPage(val items: List<ConnectFeedItem>, val skip: Int, val limit: Int, val total: Int) {
    val hasMore get() = skip + items.size < total
}

/**
 * One feed item. A post or event without its own space name or avatar
 * takes the item's. Unknown types are events, as in Flutter.
 */
fun parseConnectFeedItem(json: JsonObject, language: String): ConnectFeedItem {
    val type = when (json.string("type").orEmpty().lowercase()) {
        "post" -> ConnectFeedItemType.POST
        "practice" -> ConnectFeedItemType.PRACTICE
        else -> ConnectFeedItemType.EVENT
    }
    val practiceJson = json.obj("practice")
    return ConnectFeedItem(
        type = type,
        feedAt = json.instant("feed_at") ?: json.instant("practice_at"),
        isJoined = json.bool("is_joined") ?: false,
        groupId = json.string("group_id").orEmpty(),
        groupName = json.string("group_name").orEmpty(),
        groupSlug = json.string("group_slug"),
        groupAvatarUrl = json.string("group_avatar_url"),
        post = json.obj("post")?.let { parseConnectPost(it.withSpaceOf(json)) },
        event = json.obj("event")?.let { parseGroupEvent(it.withSpaceOf(json), language) },
        // The nested practice when sent; else the item itself carries its fields, as Flutter reads it.
        practice = if (practiceJson != null || type == ConnectFeedItemType.PRACTICE) parseGroupPractice(practiceJson ?: json, language) else null,
    )
}

/** `{items, skip, limit, total}`. Items missing the content their type names are dropped. */
fun parseConnectFeedPage(json: JsonObject, language: String): ConnectFeedPage {
    val items = json.objects("items").map { parseConnectFeedItem(it, language) }.filter {
        when (it.type) {
            ConnectFeedItemType.POST -> it.post != null
            ConnectFeedItemType.EVENT -> it.event != null
            ConnectFeedItemType.PRACTICE -> it.practice != null
        }
    }
    return ConnectFeedPage(items, json.int("skip") ?: 0, json.int("limit") ?: items.size, json.int("total") ?: items.size)
}

/** The content with the item's space name when its own is missing or empty, and its avatar when its own is missing or null. */
private fun JsonObject.withSpaceOf(item: JsonObject): JsonObject {
    val fields = toMutableMap()
    val name = item.string("group_name")
    if (string("group_name").isNullOrEmpty() && !name.isNullOrEmpty()) fields["group_name"] = JsonPrimitive(name)
    if (this["group_avatar_url"].isNullJson()) fields["group_avatar_url"] = item["group_avatar_url"] ?: JsonNull
    return JsonObject(fields)
}

private fun JsonElement?.isNullJson() = this == null || this is JsonNull
