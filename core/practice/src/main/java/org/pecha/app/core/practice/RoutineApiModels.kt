package org.pecha.app.core.practice

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.timer.PresetTimer

/*
 * Routine request and response bodies. Ported from Flutter
 * `practice/data/models/routine_api_models.dart` (WeBuddhist-app d3a07e671).
 * Checked against v1 `RoutineResponse`, `RoutineWithTimeBlocksResponse`,
 * `TimeBlockDTO`, `SessionDTO`, `CreateTimeBlockRequest`,
 * `UpdateTimeBlockRequest` and `SessionRequest`.
 */

enum class SessionType(val wire: String) {
    PLAN("PLAN"),
    SERIES("SERIES"),
    RECITATION("RECITATION"),
    TIMER("TIMER"),
    ACCUMULATOR("ACCUMULATOR"),
    GROUP_RECITATION_COLLECTION("GROUP_RECITATION_COLLECTION"),
    RECITATION_COLLECTION("RECITATION_COLLECTION"),
    GROUP_ACCUMULATOR("GROUP_ACCUMULATOR"),

    /** A type this build does not know; the wire value rides along on [SessionDto.rawSessionType]. */
    UNKNOWN("UNKNOWN"),
    ;

    companion object {
        /** Case-insensitive; never throws, so one new session type cannot blank the routine. */
        fun fromWire(value: String): SessionType =
            entries.firstOrNull { it != UNKNOWN && it.wire.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}

// Requests

data class SessionRequest(
    val sessionType: SessionType,
    /** For a timer: the saved timer's id, or empty for a bare duration. */
    val sourceId: String,
    val displayOrder: Int,
    /** Required by the API for a timer. */
    val durationMs: Int? = null,
    /** Sent instead of [sessionType]'s value, for sessions of a type this build does not know. */
    val rawSessionType: String? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("session_type", rawSessionType ?: sessionType.wire)
        when {
            sessionType == SessionType.ACCUMULATOR -> put("accumulator_id", sourceId)
            sessionType == SessionType.GROUP_ACCUMULATOR -> put("group_accumulator_id", sourceId)
            sessionType != SessionType.TIMER || sourceId.isNotEmpty() -> put("source_id", sourceId)
        }
        put("display_order", displayOrder)
        durationMs?.let { put("duration_ms", it) }
    }
}

/** Body of a time block create and update (a PUT replaces every session, and a null title clears it). */
data class TimeBlockRequest(
    val time: String,
    val timeInt: Int,
    val title: String? = null,
    val notificationEnabled: Boolean = true,
    val sessions: List<SessionRequest>,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("time", time)
        put("time_int", timeInt)
        title?.let { put("title", it) }
        put("notification_enabled", notificationEnabled)
        put("sessions", buildJsonArray { sessions.forEach { add(it.toJson()) } })
    }
}

// Responses

data class SessionDto(
    val id: String,
    val sessionType: SessionType,
    /** The content's id, as sent back when re-syncing (see [fromJson]). */
    val sourceId: String,
    val title: String = "",
    val language: String = "",
    val coverImage: ResponsiveImage? = null,
    val displayOrder: Int = 0,
    val durationMs: Int? = null,
    val startDate: Instant? = null,
    val startedAt: Instant? = null,
    val currentPlanId: String? = null,
    val currentPlanTitle: String? = null,
    val firstSegment: RecitationFirstSegment? = null,
    val itemCount: Int? = null,
    /** The `session_type` as sent, only when [sessionType] is [SessionType.UNKNOWN]. */
    val rawSessionType: String? = null,
    /** A timer session's saved timer, with its current name, sound and bells. */
    val timer: PresetTimer? = null,
) {
    companion object {
        /** Null without an `id` or `session_type`. */
        fun fromJson(json: JsonObject): SessionDto? {
            val id = json.string("id")?.ifEmpty { null } ?: return null
            val raw = json.string("session_type") ?: return null
            val type = SessionType.fromWire(raw)
            return SessionDto(
                id = id,
                sessionType = type,
                sourceId = sourceIdOf(json, type, id),
                title = json.string("title").orEmpty(),
                language = json.string("language").orEmpty(),
                coverImage = coverImageOf(json),
                displayOrder = json.int("display_order") ?: 0,
                durationMs = json.int("duration_ms") ?: json.int("duration"),
                startDate = json.instant("start_date"),
                startedAt = json.instant("started_at"),
                currentPlanId = json.string("current_plan_id"),
                currentPlanTitle = json.string("current_plan_title"),
                firstSegment = json.obj("first_segment")?.let(::firstSegmentOf),
                itemCount = json.int("item_count"),
                rawSessionType = raw.takeIf { type == SessionType.UNKNOWN },
                timer = json.obj("timer")?.let(PresetTimer::fromJson),
            )
        }

        /**
         * The id a PUT sends back: `accumulator_id` for a mala,
         * `group_accumulator_id` for a group accumulation, else `source_id`,
         * then `plan_id`, then the session's own id.
         */
        private fun sourceIdOf(json: JsonObject, type: SessionType, id: String): String {
            if (type == SessionType.ACCUMULATOR) json.string("accumulator_id")?.ifEmpty { null }?.let { return it }
            if (type == SessionType.GROUP_ACCUMULATOR) json.string("group_accumulator_id")?.ifEmpty { null }?.let { return it }
            return json.string("source_id")?.ifEmpty { null } ?: json.string("plan_id")?.ifEmpty { null } ?: id
        }

        private fun firstSegmentOf(json: JsonObject): RecitationFirstSegment? {
            val id = json.string("id") ?: return null
            return RecitationFirstSegment(id, json.string("content").orEmpty())
        }
    }
}

/**
 * `image` as an object or a single URL, else `image_url` (Flutter
 * `ImageModel.fromJsonMap`); null when there is no URL.
 */
internal fun coverImageOf(json: JsonObject): ResponsiveImage? {
    json.obj("image")?.let { o ->
        return ResponsiveImage(o.string("thumbnail"), o.string("medium"), o.string("original")).takeUnless { it.isEmpty }
    }
    json.string("image")?.ifEmpty { null }?.let { return ResponsiveImage.uniform(it) }
    return json.string("image_url")?.ifEmpty { null }?.let(ResponsiveImage::uniform)
}

data class TimeBlockDto(
    val id: String,
    val time: String,
    val timeInt: Int,
    val title: String? = null,
    val notificationEnabled: Boolean = true,
    val sessions: List<SessionDto> = emptyList(),
) {
    companion object {
        /** Null without an `id` or a time; sessions that cannot be read are skipped. */
        fun fromJson(json: JsonObject): TimeBlockDto? {
            val id = json.string("id")?.ifEmpty { null } ?: return null
            val time = json.string("time").orEmpty()
            val timeInt = json.int("time_int") ?: timeIntOf(time) ?: return null
            return TimeBlockDto(
                id = id,
                time = time,
                timeInt = timeInt,
                title = json.string("title"),
                notificationEnabled = json.bool("notification_enabled") ?: true,
                sessions = json.objects("sessions").mapNotNull(SessionDto::fromJson),
            )
        }

        /** "06:30" → 630. */
        private fun timeIntOf(time: String): Int? {
            val (h, m) = time.split(":").takeIf { it.size >= 2 } ?: return null
            return (h.toIntOrNull() ?: return null) * 100 + (m.toIntOrNull() ?: return null)
        }
    }
}

/**
 * `GET /users/me/routine` (paged) and `POST /routines` (no paging fields):
 * Flutter's `RoutineResponse` and `RoutineWithTimeBlocksResponse`.
 */
data class RoutineResponse(
    val id: String,
    val timeBlocks: List<TimeBlockDto>,
    val skip: Int = 0,
    val limit: Int = 0,
    val total: Int = 0,
) {
    companion object {
        /** Null without an `id`; blocks that cannot be read are skipped. */
        fun fromJson(json: JsonObject): RoutineResponse? {
            val id = json.string("id")?.ifEmpty { null } ?: return null
            val blocks = json.objects("time_blocks").mapNotNull(TimeBlockDto::fromJson)
            return RoutineResponse(
                id = id,
                timeBlocks = blocks,
                skip = json.int("skip") ?: 0,
                limit = json.int("limit") ?: 0,
                total = json.int("total") ?: blocks.size,
            )
        }
    }
}
