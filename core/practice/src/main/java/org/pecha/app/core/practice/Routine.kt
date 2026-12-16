package org.pecha.app.core.practice

import java.time.Instant
import java.time.LocalTime
import java.util.UUID
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.timer.PresetTimer

/*
 * The user's routine: time blocks of practice sessions. Ported from Flutter
 * `practice/data/models/routine_model.dart` (WeBuddhist-app d3a07e671),
 * without its Hive JSON (`toJson` / `tryFromJson`): the routine is stored as
 * the API sent it, and Flutter's `routine_data` box is not moved over.
 */

enum class RoutineItemType {
    PLAN,
    SERIES,
    RECITATION,
    TIMER,
    ACCUMULATOR,
    GROUP_RECITATION_COLLECTION,
    MY_RECITATION_COLLECTION,
    GROUP_ACCUMULATOR,

    /** A session type this build does not know; kept so re-syncing a block never drops it. */
    UNKNOWN,
}

/** The first lines of a recitation, shown under its title. */
data class RecitationFirstSegment(val id: String, val content: String)

data class RoutineItem(
    /** The content's id; for a timer, the session row's id (a block may hold one timer twice). */
    val id: String,
    val title: String,
    val type: RoutineItemType,
    val coverImage: ResponsiveImage? = null,
    val enrolledAt: Instant? = null,
    val language: String? = null,
    val startDate: Instant? = null,
    val currentPlanId: String? = null,
    val currentPlanTitle: String? = null,
    /** Timer items only. */
    val durationMs: Int? = null,
    /** Recitation items: preview text. */
    val firstSegment: RecitationFirstSegment? = null,
    /** Recitation collection items: number of chants. */
    val itemCount: Int? = null,
    /** The API's `session_type` for [RoutineItemType.UNKNOWN] items, sent back unchanged. */
    val rawSessionType: String? = null,
    /** Timer items: the saved timer played. Null for a bare duration. */
    val timer: PresetTimer? = null,
) {
    /** Smallest cover URL: notifications and placeholders. */
    val imageUrl: String? get() = coverImage?.displayUrl

    /**
     * True when this session is the standalone plan [planId]. Older payloads
     * stored a plan as a series with the plan's id; those still match.
     */
    fun representsStandalonePlan(planId: String): Boolean =
        id == planId && (type == RoutineItemType.PLAN || type == RoutineItemType.SERIES)
}

data class RoutineBlock(
    val time: LocalTime,
    val id: String = UUID.randomUUID().toString(),
    /** The user's title for the block; null when unset (see [normalizeTitle]). */
    val title: String? = null,
    val notificationEnabled: Boolean = true,
    val items: List<RoutineItem> = emptyList(),
    /** The server's time block id; null for a block not created yet. */
    val apiTimeBlockId: String? = null,
) {
    val timeInMinutes: Int get() = time.hour * 60 + time.minute

    /** The block's reminder id, the same as Flutter computes for a block id, so its scheduled reminders can be found. */
    val notificationId: Int get() = stableNotificationId(id)

    /** "12:30 PM". */
    val formattedTime: String get() = formatRoutineTime(time)

    companion object {
        /** Backend `routine_time_blocks.title` is VARCHAR(255). */
        const val TITLE_MAX_LENGTH = 255

        /** Trims, and makes a blank title null, as the backend does. */
        fun normalizeTitle(raw: String?): String? = raw?.trim()?.ifEmpty { null }

        /**
         * FNV-1a (32 bit) of [id] mapped to 1000..999999, clear of system
         * (0–99) and legacy (100–999) ids. Flutter `_generateStableNotificationId`.
         */
        fun stableNotificationId(id: String): Int {
            var hash = 0x811c9dc5L
            for (c in id) {
                hash = hash xor c.code.toLong()
                hash = (hash * 0x01000193L) and 0xFFFFFFFFL
            }
            return (hash % 998_999L).toInt() + 1000
        }
    }
}

data class RoutineData(
    val blocks: List<RoutineBlock> = emptyList(),
    /** The server's routine id; null before the first block is created. */
    val apiRoutineId: String? = null,
) {
    val isEmpty: Boolean get() = blocks.isEmpty()

    val hasItems: Boolean get() = blocks.any { it.items.isNotEmpty() }

    val isAtMaxBlocks: Boolean get() = blocks.size >= MAX_BLOCKS

    /** Blocks by time of day, earliest first. */
    fun sortedByTime(): RoutineData = copy(blocks = blocks.sortedBy { it.timeInMinutes })

    companion object {
        const val MAX_BLOCKS = 20
    }
}
