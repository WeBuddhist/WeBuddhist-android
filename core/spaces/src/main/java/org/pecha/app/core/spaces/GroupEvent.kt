package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.double
import org.pecha.app.core.json.image
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.localized
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.model.visibleUserName

/*
 * A space's event. Ported from Flutter `group_profile/data/models/group_event_model.dart`
 * and `domain/entities/group_event.dart` (WeBuddhist-app d3a07e671). v2
 * responses say `space_*` where v1 says `group_*`; both are read.
 */

data class GroupEventLink(
    val id: String,
    val type: String,
    val url: String,
    val label: String? = null,
    val language: String? = null,
    val displayOrder: Int = 0,
)

/** How one person attends: `participation_type` from the API. */
enum class GroupEventParticipationType(val apiValue: String) {
    ONLINE("online"),
    OFFLINE("offline"),
    ;

    companion object {
        /** Null when absent or unknown (`hybrid` is an event format, not a choice). */
        fun fromApi(value: String?) = entries.firstOrNull { it.apiValue == value }
    }
}

data class GroupEventParticipant(
    val userId: String,
    val createdAt: Instant? = null,
    val username: String? = null,
    val fullname: String? = null,
    val avatarUrl: String? = null,
    val participationType: GroupEventParticipationType? = null,
    /** The name the user picked in Edit profile (`display_name`). */
    val userDisplayName: String? = null,
) {
    /** The display name, then the full name, then the username, then "Participant". */
    val displayName get() = visibleUserName(userDisplayName, fullname, username, fallback = "Participant")
}

data class GroupEventLocation(
    val id: String,
    val groupId: String,
    val name: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/** A plan, series, accumulator or recitation collection attached to an event. */
data class GroupEventPracticeRef(val id: String, val name: String, val imageUrl: String? = null)

/** One accumulation on an event; its format says which attendance mode feeds it. */
data class GroupEventAccumulation(
    val id: String,
    val groupAccumulatorId: String,
    val format: GroupEventParticipationType? = null,
    /** `manual_in_person` (an admin records the counts) or `offline_participants` (attendees log them). */
    val countMode: String? = null,
    val displayOrder: Int = 0,
    val groupAccumulator: GroupEventPracticeRef? = null,
) {
    /** An admin records this accumulation's counts day by day; older rows without a mode follow the in-person format. */
    val isAdminCounted get() = if (countMode == null) format == GroupEventParticipationType.OFFLINE else countMode == MANUAL_IN_PERSON

    val title get() = groupAccumulator?.name?.trim().orEmpty()

    companion object {
        const val MANUAL_IN_PERSON = "manual_in_person"
    }
}

/**
 * The accumulation that owns the leaderboard and takes logged counts: the
 * first online one, else the first without a format (a legacy single
 * accumulator). Null when every one is in-person, which shows progress only.
 */
val List<GroupEventAccumulation>.primary: GroupEventAccumulation?
    get() = firstOrNull { it.format == GroupEventParticipationType.ONLINE } ?: firstOrNull { it.format == null }

/** Top-to-bottom rows for the accumulations tab: display order reversed, [primary] last, right above its leaderboard. */
val List<GroupEventAccumulation>.displayRows: List<GroupEventAccumulation>
    get() {
        val main = primary
        return asReversed().filter { it !== main } + listOfNotNull(main)
    }

data class GroupEventRecurrence(
    /** `DAILY`, `WEEKLY`, `MONTHLY` or `YEARLY`. */
    val frequency: String,
    val dateSystem: String? = null,
    val month: Int? = null,
    val day: Int? = null,
    val durationDays: Int? = null,
)

data class GroupEvent(
    val id: String,
    val groupId: String,
    val startDate: Instant? = null,
    val endDate: Instant? = null,
    val isOneDay: Boolean = false,
    val featured: Boolean = false,
    val isRecurring: Boolean = false,
    val recurrence: GroupEventRecurrence? = null,
    val occurrenceDate: Instant? = null,
    val title: String = "",
    val description: String? = null,
    val language: String? = null,
    val image: ResponsiveImage? = null,
    val participantCount: Int = 0,
    val isJoined: Boolean = false,
    val links: List<GroupEventLink> = emptyList(),
    val youtube: List<GroupEventLink> = emptyList(),
    val planId: String? = null,
    val seriesId: String? = null,
    val accumulatorId: String? = null,
    val groupAccumulatorId: String? = null,
    val mantraId: String? = null,
    val timerId: String? = null,
    val groupRecitationCollectionId: String? = null,
    val plan: GroupEventPracticeRef? = null,
    val series: GroupEventPracticeRef? = null,
    val accumulator: GroupEventPracticeRef? = null,
    val groupAccumulator: GroupEventPracticeRef? = null,
    /** Sorted by display order. */
    val accumulations: List<GroupEventAccumulation> = emptyList(),
    val groupRecitationCollection: GroupEventPracticeRef? = null,
    val groupName: String? = null,
    val groupAvatarUrl: String? = null,
    val locationId: String? = null,
    val location: GroupEventLocation? = null,
    /** `online`, `offline` or `hybrid`. */
    val eventFormat: String? = null,
    /** IANA zone of [startTime] and [endTime], such as `Asia/Kolkata`. */
    val timezone: String? = null,
    /** Daily window as `HH:mm` in [timezone]; null means all day. */
    val startTime: String? = null,
    val endTime: String? = null,
    /** The caller's own choice; null when not joined or undecided. */
    val myParticipationType: GroupEventParticipationType? = null,
    /** Whether the event's chat room (prayer requests) is on. */
    val chatEnabled: Boolean = false,
    /** Null until the room is created on first use. */
    val chatRoomId: String? = null,
    /** Live prayer requests in the event's room; 0 until the room exists. */
    val prayerRequestCount: Int = 0,
    /** The running space's tradition code; only event details send it. */
    val traditionCode: String? = null,
) {
    /** True while [now] is inside the event's dates and its daily window. */
    fun isLiveAt(now: Instant) = isEventLiveAt(now, startDate, endDate, timezone, startTime, endTime)

    /** A plan, a series or a recitation collection makes the event a puja to enter. */
    val hasPuja get() = plan != null || series != null || practiceCollectionId != null

    /** The recitation collection the event's practice opens; null when a plan or series is attached, since those win. */
    val practiceCollectionId: String?
        get() {
            if (plan != null || series != null || planId != null || seriesId != null) return null
            return (groupRecitationCollection?.id ?: groupRecitationCollectionId)?.trim()?.ifEmpty { null }
        }

    /** [accumulations], or the legacy single [groupAccumulator] as one row without a format. */
    val allAccumulations: List<GroupEventAccumulation>
        get() = accumulations.ifEmpty {
            groupAccumulator?.let { listOf(GroupEventAccumulation(id = "", groupAccumulatorId = it.id, groupAccumulator = it)) }.orEmpty()
        }

    val primaryAccumulation get() = allAccumulations.primary
}

data class GroupEventsPage(val events: List<GroupEvent>, val total: Int = 0, val skip: Int = 0, val limit: Int = 20) {
    val hasMore get() = skip + events.size < total
}

data class GroupEventParticipantsPage(
    val participants: List<GroupEventParticipant>,
    val skip: Int = 0,
    val limit: Int = 20,
    val total: Int = 0,
) {
    val hasMore get() = skip + participants.size < total
}

/** An event from a list or its detail. [language] picks the metadata when the backend sends one per language. */
fun parseGroupEvent(json: JsonObject, language: String? = null): GroupEvent {
    val meta = json.localized("metadata", language)
    return GroupEvent(
        id = json.string("id").orEmpty(),
        groupId = json.either("group_id", "space_id").orEmpty(),
        startDate = json.instant("start_date"),
        endDate = json.instant("end_date"),
        isOneDay = json.bool("is_one_day") ?: false,
        featured = json.bool("featured") ?: false,
        isRecurring = json.bool("is_recurring") ?: false,
        recurrence = json.obj("recurrence")?.let {
            GroupEventRecurrence(
                frequency = it.string("frequency").orEmpty(),
                dateSystem = it.string("date_system"),
                month = it.int("month"),
                day = it.int("day"),
                durationDays = it.int("duration_days"),
            )
        },
        occurrenceDate = json.instant("occurrence_date"),
        title = meta?.string("name").orEmpty(),
        description = meta?.string("description"),
        language = meta?.let { it.string("language").orEmpty() },
        image = json.image("image"),
        participantCount = json.int("participant_count") ?: 0,
        isJoined = json.bool("is_joined") ?: false,
        links = json.objects("links").map(::parseLink),
        youtube = json.objects("youtube").map(::parseLink),
        planId = json.string("plan_id"),
        seriesId = json.string("series_id"),
        accumulatorId = json.string("accumulator_id"),
        groupAccumulatorId = json.either("group_accumulator_id", "space_accumulator_id"),
        mantraId = json.string("mantra_id"),
        timerId = json.string("timer_id"),
        groupRecitationCollectionId = json.either("group_recitation_collection_id", "space_recitation_collection_id"),
        plan = practiceRef(json.obj("plan")),
        series = practiceRef(json.obj("series")),
        accumulator = practiceRef(json.obj("accumulator")),
        groupAccumulator = practiceRef(json.obj("group_accumulator") ?: json.obj("space_accumulator")),
        accumulations = json.objects("accumulations").map(::parseAccumulation)
            .filter { it.groupAccumulatorId.isNotEmpty() }
            .sortedBy { it.displayOrder },
        groupRecitationCollection = practiceRef(json.obj("group_recitation_collection") ?: json.obj("space_recitation_collection")),
        groupName = json.either("group_name", "space_name"),
        groupAvatarUrl = json.either("group_avatar_url", "space_avatar_url"),
        locationId = json.string("location_id"),
        location = json.obj("location")?.let {
            GroupEventLocation(
                id = it.string("id").orEmpty(),
                groupId = it.either("group_id", "space_id").orEmpty(),
                name = it.string("name").orEmpty(),
                latitude = it.double("latitude"),
                longitude = it.double("longitude"),
            )
        },
        eventFormat = json.string("event_format"),
        timezone = json.string("timezone"),
        startTime = json.string("start_time"),
        endTime = json.string("end_time"),
        myParticipationType = GroupEventParticipationType.fromApi(json.string("my_participation_type")),
        chatEnabled = json.bool("chat_enabled") ?: false,
        chatRoomId = json.string("chat_room_id"),
        prayerRequestCount = json.int("prayer_request_count") ?: 0,
        // `{id, code, name}`: v2 sends `space_tradition`, v1 `group_tradition`.
        traditionCode = (json.obj("space_tradition") ?: json.obj("group_tradition"))?.string("code"),
    )
}

/** `{events, total, skip, limit}`. */
fun parseGroupEventsPage(json: JsonObject, language: String? = null) = GroupEventsPage(
    events = json.objects("events").map { parseGroupEvent(it, language) },
    total = json.int("total") ?: 0,
    skip = json.int("skip") ?: 0,
    limit = json.int("limit") ?: 20,
)

fun parseGroupEventParticipant(json: JsonObject) = GroupEventParticipant(
    userId = json.string("user_id").orEmpty(),
    createdAt = json.instant("created_at"),
    username = json.string("username"),
    fullname = json.string("fullname"),
    userDisplayName = json.string("display_name"),
    avatarUrl = json.string("avatar_url"),
    participationType = GroupEventParticipationType.fromApi(json.string("participation_type")),
)

/** `{participants, skip, limit, total}`. */
fun parseGroupEventParticipantsPage(json: JsonObject) = GroupEventParticipantsPage(
    participants = json.objects("participants").map(::parseGroupEventParticipant),
    skip = json.int("skip") ?: 0,
    limit = json.int("limit") ?: 20,
    total = json.int("total") ?: 0,
)

private fun JsonObject.either(v1: String, v2: String) = string(v1) ?: string(v2)

private fun parseLink(json: JsonObject) = GroupEventLink(
    id = json.string("id").orEmpty(),
    type = json.string("type").orEmpty(),
    url = json.string("url").orEmpty(),
    label = json.string("label"),
    language = json.string("language"),
    displayOrder = json.int("display_order") ?: 0,
)

/** A reference without an id is none. */
private fun practiceRef(json: JsonObject?): GroupEventPracticeRef? {
    val id = json?.string("id").orEmpty().ifEmpty { return null }
    return GroupEventPracticeRef(id = id, name = json?.string("name").orEmpty(), imageUrl = json?.string("image_url"))
}

private fun parseAccumulation(json: JsonObject): GroupEventAccumulation {
    val ref = practiceRef(json.obj("group_accumulator") ?: json.obj("space_accumulator"))
    return GroupEventAccumulation(
        id = json.string("id").orEmpty(),
        groupAccumulatorId = json.either("group_accumulator_id", "space_accumulator_id") ?: ref?.id.orEmpty(),
        format = GroupEventParticipationType.fromApi(json.string("event_format")),
        countMode = json.string("count_mode"),
        displayOrder = json.int("display_order") ?: 0,
        groupAccumulator = ref,
    )
}
