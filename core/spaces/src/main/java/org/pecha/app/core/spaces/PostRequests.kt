package org.pecha.app.core.spaces

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * What a post's author sends. Ported from Flutter
 * `group_profile/data/models/group_post_model.dart` (WeBuddhist-app
 * d3a07e671); checked against v1 `CreateGroupPostRequest`.
 */

/** A photo or video, by the key `POST /cms/media/upload` gave it. */
data class GroupPostMediaRequest(
    val mediaKey: String,
    val displayOrder: Int,
    val mediaType: String = "IMAGE",
    val thumbnailKey: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Int? = null,
) {
    /** Every field, unset ones as null, as Flutter sends them. */
    fun toJson() = buildJsonObject {
        put("media_type", mediaType)
        put("media_key", mediaKey)
        put("thumbnail_key", thumbnailKey)
        put("width", width)
        put("height", height)
        put("duration_ms", durationMs)
        put("display_order", displayOrder)
    }
}

data class GroupPostLinkRequest(val type: String, val url: String, val displayOrder: Int, val label: String? = null) {
    /** A missing or empty label is left out. */
    fun toJson() = buildJsonObject {
        put("type", type)
        put("url", url)
        if (!label.isNullOrEmpty()) put("label", label)
        put("display_order", displayOrder)
    }
}

data class CreateGroupPostRequest(
    val caption: String = "",
    val status: String = "PUBLISHED",
    val publishedAt: Instant? = null,
    val media: List<GroupPostMediaRequest> = emptyList(),
    val links: List<GroupPostLinkRequest> = emptyList(),
) {
    fun toJson() = buildJsonObject {
        put("caption", caption)
        put("status", status)
        publishedAt?.let { put("published_at", DateTimeFormatter.ISO_INSTANT.format(it.atOffset(ZoneOffset.UTC))) }
        put("media", mediaJson(media))
        put("links", linksJson(links))
    }
}

internal fun mediaJson(media: List<GroupPostMediaRequest>) = buildJsonArray { media.forEach { add(it.toJson()) } }

internal fun linksJson(links: List<GroupPostLinkRequest>) = buildJsonArray { links.forEach { add(it.toJson()) } }
