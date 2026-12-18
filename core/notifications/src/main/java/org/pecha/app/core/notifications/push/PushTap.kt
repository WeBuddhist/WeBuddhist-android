package org.pecha.app.core.notifications.push

/** FCM `session_type` values in a push's data. Flutter `PushSessionType`. */
object PushSessionType {
    const val PLAN = "PLAN"
    const val SERIES = "SERIES"
    const val RECITATION = "RECITATION"
    const val RECITATION_COLLECTION = "RECITATION_COLLECTION"
    const val ACCUMULATION = "ACCUMULATION"
    const val TIMER = "TIMER"
    const val VERSE_OF_DAY = "VERSE_OF_DAY"
    const val VERSE = "VERSE"
    const val QUOTE = "QUOTE"
    const val DAILY_VERSE = "DAILY_VERSE"
    const val VERSE_OF_THE_DAY = "VERSE_OF_THE_DAY"

    /** `CHAT_MESSAGE`, `PRAYER_REQUEST` and `PRAYER_RECEIVED`: every push from a room. See [PushChatKind]. */
    const val CHAT = "CHAT"

    /** A new post in a group the user follows. */
    const val GROUP_POST = "GROUP_POST"

    const val EVENT = "EVENT"

    /** "Starting soon" / "starting now" for a joined event; `source_id` is the event id. */
    const val EVENT_REMINDER = "EVENT_REMINDER"

    /** `JOIN_REQUEST_CREATED` and `JOIN_REQUEST_DECIDED`; both land on the group's profile. */
    const val GROUP = "GROUP"

    fun isVerseOfDay(sessionType: String) =
        sessionType == VERSE_OF_DAY || sessionType == VERSE || sessionType == QUOTE ||
            sessionType == DAILY_VERSE || sessionType == VERSE_OF_THE_DAY
}

/** FCM `chat_kind` values that come with [PushSessionType.CHAT]. */
object PushChatKind {
    const val PRIVATE = "PRIVATE"

    /** Chat messages open group chat; prayer pushes open the space's prayer requests. */
    const val GROUP = "GROUP"

    /** An event room is only prayer requests, so a tap opens those. */
    const val EVENT = "EVENT"
}

/** `notification_type` of the room pushes about a prayer request rather than a message. */
object PushPrayerNotificationType {
    const val PRAYER_REQUEST = "PRAYER_REQUEST"
    const val PRAYER_RECEIVED = "PRAYER_RECEIVED"

    fun matches(type: String) = type == PRAYER_REQUEST || type == PRAYER_RECEIVED
}

/** Where a push tap lands. Flutter `PushTapTarget`. */
enum class PushTapTarget {
    Home,
    Practice,
    PracticeMyPractices,
    SeriesDetail,
    Timers,
    GroupChat,

    /** Keyed by room id. */
    DirectChat,
    PostDetail,
    EventDetail,
    GroupProfile,

    /** Keyed by event id. */
    EventPrayerRequests,

    /** Keyed by group id. */
    GroupPrayerRequests,
}

/**
 * Where a push's data leads. [sourceId] is the id to route with: usually the
 * payload's `source_id`, but a group chat push carries the room there and
 * routes by `group_id`. [resolvesRoom]: [sourceId] is a room, whose event or
 * group is looked up before the prayer requests open.
 */
data class PushTapResolution(
    val target: PushTapTarget,
    val sourceId: String? = null,
    val resolvesRoom: Boolean = false,
)

/**
 * Maps a push's data to where its tap lands, without navigating. Ported from
 * Flutter `resolvePushTap`, branch for branch. Verse of the day and unknown or
 * empty payloads land on Home, where the verse card is.
 */
fun resolvePushTap(data: Map<String, String>): PushTapResolution {
    val sessionType = sessionTypeOf(data)
    val sourceId = data.text("source_id")
    return when {
        sessionType == PushSessionType.PLAN && sourceId.isNotEmpty() ->
            PushTapResolution(PushTapTarget.PracticeMyPractices, sourceId)
        sessionType == PushSessionType.SERIES && sourceId.isNotEmpty() ->
            PushTapResolution(PushTapTarget.SeriesDetail, sourceId)
        sessionType == PushSessionType.TIMER -> PushTapResolution(PushTapTarget.Timers)
        sessionType == PushSessionType.RECITATION ||
            sessionType == PushSessionType.RECITATION_COLLECTION ||
            sessionType == PushSessionType.ACCUMULATION -> PushTapResolution(PushTapTarget.Practice)
        sessionType == PushSessionType.CHAT -> chatResolution(data, roomId = sourceId)
        sessionType == PushSessionType.GROUP_POST && sourceId.isNotEmpty() ->
            PushTapResolution(PushTapTarget.PostDetail, sourceId)
        (sessionType == PushSessionType.EVENT || sessionType == PushSessionType.EVENT_REMINDER) && sourceId.isNotEmpty() ->
            PushTapResolution(PushTapTarget.EventDetail, sourceId)
        // No join-request review screen yet: created and decided both open the profile.
        sessionType == PushSessionType.GROUP && sourceId.isNotEmpty() ->
            PushTapResolution(PushTapTarget.GroupProfile, sourceId)
        else -> PushTapResolution(PushTapTarget.Home)
    }
}

/** `session_type`, else `type`, upper-cased. */
internal fun sessionTypeOf(data: Map<String, String>): String =
    data.text("session_type").ifEmpty { data.text("type") }.uppercase()

private fun chatResolution(data: Map<String, String>, roomId: String): PushTapResolution {
    eventRoomResolution(data, roomId)?.let { return it }
    groupPrayerResolution(data, roomId)?.let { return it }
    val kind = data.text("chat_kind").uppercase()
    // source_id is the room; group chat is keyed by group.
    val groupId = data.text("group_id")
    if (kind == PushChatKind.GROUP && groupId.isNotEmpty()) return PushTapResolution(PushTapTarget.GroupChat, groupId)
    if (kind == PushChatKind.PRIVATE && roomId.isNotEmpty()) return PushTapResolution(PushTapTarget.DirectChat, roomId)
    return PushTapResolution(PushTapTarget.Home)
}

/** The space's prayer requests for a prayer push from a group room; without `group_id`, looked up from the room. */
private fun groupPrayerResolution(data: Map<String, String>, roomId: String): PushTapResolution? {
    if (data.text("chat_kind").uppercase() != PushChatKind.GROUP) return null
    if (!PushPrayerNotificationType.matches(data.text("notification_type").uppercase())) return null
    val groupId = data.text("group_id")
    if (groupId.isNotEmpty()) return PushTapResolution(PushTapTarget.GroupPrayerRequests, groupId)
    if (roomId.isEmpty()) return null
    return PushTapResolution(PushTapTarget.GroupPrayerRequests, roomId, resolvesRoom = true)
}

/** An event room's prayer requests; `event_id` comes only on PRAYER_RECEIVED, otherwise looked up from the room. */
private fun eventRoomResolution(data: Map<String, String>, roomId: String): PushTapResolution? {
    if (data.text("chat_kind").uppercase() != PushChatKind.EVENT) return null
    val eventId = data.text("event_id")
    if (eventId.isNotEmpty()) return PushTapResolution(PushTapTarget.EventPrayerRequests, eventId)
    if (roomId.isEmpty()) return null
    return PushTapResolution(PushTapTarget.EventPrayerRequests, roomId, resolvesRoom = true)
}

private fun Map<String, String>.text(key: String) = this[key]?.trim().orEmpty()
