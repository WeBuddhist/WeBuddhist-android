package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.image
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.localized
import org.pecha.app.core.json.looseBool
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.json.strings
import org.pecha.app.core.model.ResponsiveImage

/*
 * A space ("group" in the API and in Flutter, whose names are kept so a port
 * traces 1:1). Ported from Flutter `group_profile/data/models/group_profile_model.dart`
 * and `domain/entities/group_profile.dart` (WeBuddhist-app d3a07e671).
 */

enum class GroupType {
    COMMUNITY,
    PAGE,
    ;

    val isPage get() = this == PAGE

    companion object {
        /** Anything but `PAGE` is a community. */
        fun fromApi(value: String?) = if (value?.uppercase() == "PAGE") PAGE else COMMUNITY
    }
}

enum class GroupJoinRequestStatus(val apiValue: String) {
    PENDING("PENDING"),
    APPROVED("APPROVED"),
    REJECTED("REJECTED"),
    ;

    companion object {
        fun fromApi(value: String?) = entries.firstOrNull { it.apiValue == value?.uppercase() }
    }
}

data class GroupProfileSocialLink(val id: String, val platform: String, val url: String)

data class GroupProfileSeries(
    val id: String,
    val title: String,
    val subTitle: String? = null,
    val description: String? = null,
    val image: ResponsiveImage? = null,
    val featured: Boolean = false,
    val planCount: Int = 0,
    val totalDays: Int = 0,
    val startDate: Instant? = null,
    val endDate: Instant? = null,
    val enrolledCount: Int = 0,
    /** true: enrolled with this space; false: with another space; null: not enrolled with a space. */
    val isGroupEnrolled: Boolean? = null,
)

data class GroupProfile(
    val id: String,
    val slug: String = "",
    val groupType: GroupType = GroupType.COMMUNITY,
    val isPublic: Boolean = false,
    val title: String = "",
    val subTitle: String? = null,
    val description: String? = null,
    val descriptionLong: String? = null,
    val avatarUrl: String? = null,
    val bannerUrl: String? = null,
    val isFollowing: Boolean = false,
    val tags: List<String> = emptyList(),
    val socialLinks: List<GroupProfileSocialLink> = emptyList(),
    val series: List<GroupProfileSeries> = emptyList(),
    val joinerCount: Int = 0,
    val followerCount: Int = 0,
    val memberCount: Int = 0,
    val myJoinRequestStatus: GroupJoinRequestStatus? = null,
    /** The space's tradition code (`pali`, `chinese`, `tibetan`); null when the profile did not say. */
    val traditionCode: String? = null,
) {
    val isPrivateCommunity get() = groupType == GroupType.COMMUNITY && !isPublic

    val memberOrFollowerCount get() = if (groupType.isPage) followerCount else joinerCount

    val isTheravada get() = traditionCode == THERAVADA

    /** A join or leave seen before the server answers: followers for a page, joiners and members for a community; never below 0. */
    fun withMemberCountDelta(delta: Int): GroupProfile = when {
        delta == 0 -> this
        groupType.isPage -> copy(followerCount = (followerCount + delta).coerceAtLeast(0))
        else -> copy(joinerCount = (joinerCount + delta).coerceAtLeast(0), memberCount = (memberCount + delta).coerceAtLeast(0))
    }

    companion object {
        /** Flutter `TraditionCodes.theravada`. */
        const val THERAVADA = "pali"
    }
}

/**
 * `GET /author/groups/{id}` (v1) or `/api/v2/spaces/{id}`. [language] picks
 * the metadata when the backend sends one per language.
 */
fun parseGroupProfile(json: JsonObject, language: String? = null): GroupProfile {
    val meta = json.localized("metadata", language)
    return GroupProfile(
        id = json.string("id").orEmpty(),
        slug = json.string("slug").orEmpty(),
        // v2 says `space_type` where v1 said `group_type`.
        groupType = GroupType.fromApi(json.string("space_type") ?: json.string("group_type")),
        isPublic = json.bool("is_public") ?: false,
        title = meta?.string("title").orEmpty(),
        subTitle = meta?.string("sub_title"),
        description = meta?.string("description"),
        descriptionLong = meta?.string("description_long"),
        avatarUrl = json.string("avatar_url"),
        bannerUrl = json.string("banner_url"),
        isFollowing = json.bool("is_following") ?: false,
        tags = json.strings("tags"),
        socialLinks = json.objects("social_links").map {
            GroupProfileSocialLink(it.string("id").orEmpty(), it.string("platform").orEmpty(), it.string("url").orEmpty())
        },
        series = json.objects("series").map { parseGroupProfileSeries(it, language) },
        joinerCount = json.int("joiner_count") ?: 0,
        followerCount = json.int("follower_count") ?: 0,
        memberCount = json.int("member_count") ?: 0,
        myJoinRequestStatus = GroupJoinRequestStatus.fromApi(json.string("my_join_request_status")),
        traditionCode = json.obj("tradition")?.string("code"),
    )
}

/** A series a space runs, as listed on its profile and in its practices. */
fun parseGroupProfileSeries(json: JsonObject, language: String? = null): GroupProfileSeries {
    val meta = json.localized("metadata", language)
    return GroupProfileSeries(
        id = json.string("id").orEmpty(),
        title = meta?.string("title").orEmpty(),
        subTitle = meta?.string("sub_title"),
        description = meta?.string("description"),
        image = json.image("image"),
        featured = json.bool("featured") ?: false,
        planCount = json.int("plan_count") ?: 0,
        totalDays = json.int("total_days") ?: 0,
        startDate = json.instant("start_date"),
        endDate = json.instant("end_date"),
        enrolledCount = json.int("enrolled_count") ?: 0,
        isGroupEnrolled = json.looseBool("is_group_enrolled"),
    )
}
