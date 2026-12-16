package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.image
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.model.visibleUserName

/*
 * A space's accumulation: a shared count toward a target, of a mantra or a
 * text. Ported from Flutter `group_profile/data/models/group_accumulator_model.dart`,
 * `domain/entities/group_accumulator.dart` and the mantra parts of
 * `mala/data/models/accumulator_model.dart` and `mala/domain/entities/mantra.dart`
 * (WeBuddhist-app d3a07e671); checked against v1 `GroupAccumulatorDTO`,
 * `GroupAccumulatorDetailDTO`, `GroupAccumulatorMemberDTO` and `PresetMantraDTO`.
 * v2 responses (`space_id`) are read after `v1KeysFromV2`.
 */

/** Standard beads in one mala round, for a mala that sets none. The accumulator's target is a separate lifetime goal. */
const val BEADS_PER_ROUND = 108

/**
 * The mantra content of a preset or a space accumulation (`PresetMantraDTO`).
 * The server localizes [text], [title] and [pronunciation] by the `language`
 * query. Here in core because spaces and the mala feature both show it.
 */
data class MantraText(
    val id: String,
    /** The mantra script itself, such as the stacked Tibetan glyphs. */
    val text: String,
    val title: String? = null,
    /** Transliteration, such as "Om Mani Padme Hum". */
    val pronunciation: String? = null,
    val audioUrl: String? = null,
    val beadImageUrl: String? = null,
    /** Deity artwork shown above the mantra. */
    val deityImage: ResponsiveImage? = null,
    /** The round size the server set; read [roundSize] instead. */
    val beadsPerRound: Int? = null,
) {
    /** Beads in one round: the server's, else [BEADS_PER_ROUND]; zero or less would break the count, so it falls back too. */
    val roundSize get() = beadsPerRound?.takeIf { it > 0 } ?: BEADS_PER_ROUND
}

fun parseMantraText(json: JsonObject) = MantraText(
    id = json.string("id").orEmpty(),
    text = json.string("mantra").orEmpty(),
    title = json.string("title"),
    pronunciation = json.string("pronunciation"),
    audioUrl = json.string("audio_url"),
    beadImageUrl = json.string("mala_image_url"),
    deityImage = json.image("deity_image"),
    beadsPerRound = json.int("beads_per_round"),
)

data class GroupAccumulator(
    val id: String,
    val presetAccumulatorId: String,
    val textId: String? = null,
    val mantraId: String? = null,
    /** The mantra in use: the accumulation's own, else its preset's. Null for a text accumulation. */
    val mantra: MantraText? = null,
    /** The bead skin to show (`mala_image.url`), already resolved by the server. */
    val malaImageUrl: String? = null,
    val groupId: String,
    val title: String,
    val image: ResponsiveImage? = null,
    val targetCount: Int = 0,
    val startDate: Instant? = null,
    val endDate: Instant? = null,
    val isJoined: Boolean? = null,
    val memberCount: Int = 0,
    /**
     * Everyone's count toward [targetCount]. Null when the server did not
     * send it: the public lists and feeds leave it out, only the detail
     * carries it. Null is "unknown", not zero.
     */
    val totalCount: Int? = null,
) {
    val hasTextContent get() = !textId.isNullOrEmpty()

    val hasMantraContent get() = mantra != null || !mantraId.isNullOrEmpty()

    val hasJoined get() = isJoined == true

    val progressFraction: Double get() = if (targetCount <= 0) 0.0 else ((totalCount ?: 0).toDouble() / targetCount).coerceIn(0.0, 1.0)

    /** Whole percent, rounded down, as the Practice cards show it: 109 of 1,220 is 8%, and 100% only once the target is reached. */
    val progressPercent get() = percentOf(totalCount ?: 0, targetCount)

    companion object {
        /** [total] of [target] as a whole percent, rounded down and capped at 100, in whole-number maths (0.29 * 100 is 28.99…). */
        fun percentOf(total: Int, target: Int): Int =
            if (target <= 0 || total <= 0) 0 else (total.toLong() * 100 / target).coerceIn(0, 100).toInt()
    }
}

data class GroupAccumulatorLink(
    val id: String,
    val url: String,
    val linkType: String,
    val videoId: String? = null,
    val title: String = "",
    val displayOrder: Int = 0,
) {
    val isYoutube get() = linkType.uppercase() == "YOUTUBE"
}

/** The caller's own contribution, on the detail. */
data class GroupAccumulatorUserContribution(
    val totalCount: Int = 0,
    val todayCount: Int = 0,
    val username: String = "",
    val imageUrl: String? = null,
    val fullname: String = "",
    /** The name the user picked in Edit profile (`display_name`). */
    val userDisplayName: String? = null,
) {
    val displayName get() = visibleUserName(userDisplayName, fullname, username)
}

/** `GET /group-accumulators/{id}`: the [accumulator] plus what only the detail sends. */
data class GroupAccumulatorDetail(
    val accumulator: GroupAccumulator,
    val totalTodayCount: Int = 0,
    val user: GroupAccumulatorUserContribution? = null,
    val description: String? = null,
    val links: List<GroupAccumulatorLink> = emptyList(),
) {
    /** YouTube links with a URL, in display order. */
    val youtubeLinks get() = links.filter { it.isYoutube && it.url.isNotBlank() }.sortedBy { it.displayOrder }
}

data class GroupAccumulatorMember(
    val userId: String,
    val username: String,
    val fullname: String,
    val avatarUrl: String? = null,
    val joinedAt: Instant? = null,
    val totalCount: Int = 0,
    val todayCount: Int = 0,
    /** The name the user picked in Edit profile (`display_name`). */
    val userDisplayName: String? = null,
) {
    val displayName get() = visibleUserName(userDisplayName, fullname, username)
}

enum class GroupAccumulatorMemberSort { TODAY, TOTAL }

data class GroupAccumulatorsPage(val accumulators: List<GroupAccumulator>, val total: Int, val skip: Int, val limit: Int)

data class GroupAccumulatorMembersPage(
    val members: List<GroupAccumulatorMember>,
    val memberCount: Int,
    val total: Int,
    val skip: Int,
    val limit: Int,
)

/** An accumulation from a list, a feed or a practice. */
fun parseGroupAccumulator(json: JsonObject) = GroupAccumulator(
    id = json.string("id").orEmpty(),
    presetAccumulatorId = json.string("preset_accumulator_id").orEmpty(),
    textId = json.string("text_id"),
    mantraId = json.string("mantra_id"),
    mantra = json.obj("mantra")?.let(::parseMantraText),
    malaImageUrl = json.obj("mala_image")?.string("url")?.ifEmpty { null },
    groupId = json.string("group_id").orEmpty(),
    title = json.string("title").orEmpty(),
    image = json.image("image"),
    targetCount = json.int("target_count") ?: 0,
    startDate = json.instant("start_date"),
    endDate = json.instant("end_date"),
    isJoined = json.bool("is_joined"),
    memberCount = json.int("member_count") ?: 0,
    totalCount = json.int("total_count"),
)

fun parseGroupAccumulatorDetail(json: JsonObject) = GroupAccumulatorDetail(
    accumulator = parseGroupAccumulator(json),
    totalTodayCount = json.int("total_today_count") ?: 0,
    user = json.obj("user")?.let {
        GroupAccumulatorUserContribution(
            totalCount = it.int("total_count") ?: 0,
            todayCount = it.int("today_count") ?: 0,
            username = it.string("username").orEmpty(),
            imageUrl = it.string("image"),
            fullname = it.string("fullname").orEmpty(),
            userDisplayName = it.string("display_name"),
        )
    },
    description = json.string("description"),
    links = json.objects("links").map {
        GroupAccumulatorLink(
            id = it.string("id").orEmpty(),
            url = it.string("url").orEmpty(),
            linkType = it.string("link_type").orEmpty(),
            videoId = it.string("video_id"),
            title = it.string("title").orEmpty(),
            displayOrder = it.int("display_order") ?: 0,
        )
    },
)

/** `{accumulators, total, skip, limit}`. */
fun parseGroupAccumulatorsPage(json: JsonObject) = GroupAccumulatorsPage(
    accumulators = json.objects("accumulators").map(::parseGroupAccumulator),
    total = json.int("total") ?: 0,
    skip = json.int("skip") ?: 0,
    limit = json.int("limit") ?: 0,
)

fun parseGroupAccumulatorMember(json: JsonObject) = GroupAccumulatorMember(
    userId = json.string("user_id").orEmpty(),
    username = json.string("username").orEmpty(),
    fullname = json.string("fullname").orEmpty(),
    userDisplayName = json.string("display_name"),
    avatarUrl = json.string("avatar_url"),
    joinedAt = json.instant("joined_at"),
    totalCount = json.int("total_count") ?: 0,
    todayCount = json.int("today_count") ?: 0,
)

/** `{members, member_count, total, skip, limit}`. */
fun parseGroupAccumulatorMembersPage(json: JsonObject) = GroupAccumulatorMembersPage(
    members = json.objects("members").map(::parseGroupAccumulatorMember),
    memberCount = json.int("member_count") ?: 0,
    total = json.int("total") ?: 0,
    skip = json.int("skip") ?: 0,
    limit = json.int("limit") ?: 0,
)
