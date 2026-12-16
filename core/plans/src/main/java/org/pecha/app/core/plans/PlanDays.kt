package org.pecha.app.core.plans

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.int
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.json.strings

/*
 * A plan's days, tasks and subtasks, as the catalogue serves them
 * ([PlanDay]) and as the user's copy does, with completion ([UserPlanDay]).
 * Ported from Flutter `plans/data/models/` (`plan_days_model.dart`,
 * `plan_tasks_model.dart`, `plan_subtasks_model.dart`, `task_settings.dart`,
 * `plan_group_accumulation_ref.dart`, `plan_video_model.dart`,
 * `user/user_tasks_dto.dart`, `user/user_subtasks_dto.dart`,
 * `response/user_plan_day_detail_response.dart`,
 * `response/featured_day_response.dart`,
 * `response/user_plan_day_completion_status_response.dart`) and reader
 * `PlanContentTypes` (WeBuddhist-app d3a07e671). A row without an id is
 * dropped. [PlanDay] keeps a `toJson`, so a fetched day's lock can be
 * written into a stored day list.
 */

/** Subtask `content_type` values. */
object PlanContentTypes {
    const val SOURCE_REFERENCE = "SOURCE_REFERENCE"
    const val TEXT = "TEXT"
    const val IMAGE = "IMAGE"
    const val VIDEO = "VIDEO"
    const val GROUP_ACCUMULATION = "GROUP_ACCUMULATION"
    const val GROUP_COLLECTION = "GROUP_COLLECTION"

    /** A timer the user runs: opens the timer screen, never the reader. */
    const val TIMER = "TIMER"

    /** The shortest and longest timer the backend accepts (1 second to 23:59:59). */
    const val TIMER_MIN_MS = 1_000
    const val TIMER_MAX_MS = 86_399_000

    /** [durationMs] of a TIMER subtask when in range, else null, so a bad value skips the timer instead of opening it. */
    fun validTimerDurationMs(contentType: String, durationMs: Int?): Int? {
        if (contentType.trim().uppercase() != TIMER) return null
        return durationMs?.takeIf { it in TIMER_MIN_MS..TIMER_MAX_MS }
    }
}

/** Reader hints on a task (`settings`). */
data class TaskSettings(
    val isCommentaryOpen: Boolean = false,
    val commentaryTextId: String? = null,
    val isTranslationOpen: Boolean = false,
    val translationTextId: String? = null,
    val isLive: Boolean = false,
) {
    fun toJson() = buildJsonObject {
        put("is_commentary_open", isCommentaryOpen)
        put("commentary_text_id", commentaryTextId)
        put("is_translation_open", isTranslationOpen)
        put("translation_text_id", translationTextId)
        put("is_live", isLive)
    }

    companion object {
        /** Null when `settings` is not an object; only `true` turns a switch on. */
        fun fromJson(json: JsonObject?): TaskSettings? = json?.let {
            TaskSettings(
                isCommentaryOpen = it.bool("is_commentary_open") == true,
                commentaryTextId = it.nonBlank("commentary_text_id"),
                isTranslationOpen = it.bool("is_translation_open") == true,
                translationTextId = it.nonBlank("translation_text_id"),
                isLive = it.bool("is_live") == true,
            )
        }
    }
}

/** What a GROUP_ACCUMULATION or GROUP_COLLECTION subtask points at (`reference`). */
data class PlanGroupAccumulationRef(
    val id: String,
    val title: String = "",
    val subtitle: String? = null,
    val imageUrl: String? = null,
    val groupId: String = "",
) {
    fun toJson() = buildJsonObject {
        put("id", id)
        put("title", title)
        put("subtitle", subtitle)
        put("image_url", imageUrl)
        put("group_id", groupId)
    }

    companion object {
        fun fromJson(json: JsonObject?): PlanGroupAccumulationRef? {
            val id = json?.string("id") ?: return null
            return PlanGroupAccumulationRef(id, json.string("title").orEmpty(), json.string("subtitle"), json.string("image_url"), json.string("group_id").orEmpty())
        }
    }
}

data class PlanVideo(
    val id: String,
    val url: String,
    /** Empty when the API sends none; the URL then gives it. */
    val videoId: String = "",
    val title: String? = null,
    val displayOrder: Int = 0,
) {
    val thumbnailUrl: String get() = "https://img.youtube.com/vi/$videoId/hqdefault.jpg"

    fun toJson() = buildJsonObject {
        put("id", id)
        put("url", url)
        put("video_id", videoId)
        put("title", title)
        put("display_order", displayOrder)
    }

    companion object {
        fun fromJson(json: JsonObject): PlanVideo? {
            val id = json.string("id") ?: return null
            return PlanVideo(id, json.string("url").orEmpty(), json.string("video_id").orEmpty(), json.string("title"), json.int("display_order") ?: 0)
        }
    }
}

/** What catalogue and user subtasks share, and the ids it points at. */
sealed interface PlanSubtaskContent {
    val id: String
    val contentType: String
    val referenceId: String?
    val reference: PlanGroupAccumulationRef?
    val audioUrl: String?

    /** TIMER length (`duration_ms`); null on other types. */
    val durationMs: Int?

    /** It has its own recording, which takes precedence over the day's. */
    val hasOwnAudio: Boolean get() = !audioUrl.isNullOrBlank()

    /** The space accumulation of a GROUP_ACCUMULATION subtask. */
    val groupAccumulationId: String? get() = referencedIdIf(PlanContentTypes.GROUP_ACCUMULATION)

    /** The chant book of a GROUP_COLLECTION subtask. */
    val groupCollectionId: String? get() = referencedIdIf(PlanContentTypes.GROUP_COLLECTION)

    /** [durationMs] when this is a TIMER of usable length. */
    val timerDurationMs: Int? get() = PlanContentTypes.validTimerDurationMs(contentType, durationMs)

    private fun referencedIdIf(type: String): String? =
        if (contentType.trim().uppercase() != type) null else (reference?.id ?: referenceId)?.ifEmpty { null }
}

private fun JsonObject.subtaskFields(): SubtaskFields = SubtaskFields(
    displayOrder = int("display_order"),
    duration = string("duration"),
    audioUrl = string("audio_url"),
    sourceTextId = string("source_text_id"),
    pechaSegmentId = string("pecha_segment_id"),
    segmentIds = (this["segment_ids"] as? JsonArray)?.let { strings("segment_ids") },
    startMs = int("start_ms"),
    endMs = int("end_ms"),
    referenceId = string("reference_id"),
    reference = PlanGroupAccumulationRef.fromJson(obj("reference")),
    durationMs = int("duration_ms"),
)

/** The reading position and media of a subtask, shared by both kinds. */
data class SubtaskFields(
    val displayOrder: Int? = null,
    /** As sent, e.g. `"5 min"`. */
    val duration: String? = null,
    val audioUrl: String? = null,
    val sourceTextId: String? = null,
    val pechaSegmentId: String? = null,
    val segmentIds: List<String>? = null,
    val startMs: Int? = null,
    val endMs: Int? = null,
    val referenceId: String? = null,
    val reference: PlanGroupAccumulationRef? = null,
    val durationMs: Int? = null,
) {
    fun putInto(builder: JsonObjectBuilder) = with(builder) {
        put("display_order", displayOrder)
        put("duration", duration)
        put("audio_url", audioUrl)
        put("source_text_id", sourceTextId)
        put("pecha_segment_id", pechaSegmentId)
        put("segment_ids", segmentIds?.let { ids -> buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } } } ?: JsonNull)
        put("start_ms", startMs)
        put("end_ms", endMs)
        put("reference_id", referenceId)
        put("reference", reference?.toJson() ?: JsonNull)
        put("duration_ms", durationMs)
    }
}

/** A catalogue subtask. */
data class PlanSubtask(
    override val id: String,
    override val contentType: String,
    val label: String? = null,
    val content: String? = null,
    val fields: SubtaskFields = SubtaskFields(),
) : PlanSubtaskContent {
    override val referenceId get() = fields.referenceId
    override val reference get() = fields.reference
    override val audioUrl get() = fields.audioUrl
    override val durationMs get() = fields.durationMs

    fun toJson() = buildJsonObject {
        put("id", id)
        put("label", label)
        put("content_type", contentType)
        put("content", content)
        fields.putInto(this)
    }

    companion object {
        fun fromJson(json: JsonObject): PlanSubtask? {
            val id = json.string("id") ?: return null
            return PlanSubtask(id, json.string("content_type").orEmpty(), json.string("label"), json.string("content"), json.subtaskFields())
        }
    }
}

data class PlanTask(
    val id: String,
    val title: String,
    /** Minutes. */
    val estimatedTime: Int? = null,
    val displayOrder: Int? = null,
    val subtasks: List<PlanSubtask> = emptyList(),
    val settings: TaskSettings? = null,
) {
    fun toJson() = buildJsonObject {
        put("id", id)
        put("title", title)
        put("subtasks", JsonArray(subtasks.map { it.toJson() }))
        put("estimated_time", estimatedTime)
        put("display_order", displayOrder)
        settings?.let { put("settings", it.toJson()) }
    }

    companion object {
        fun fromJson(json: JsonObject): PlanTask? {
            val id = json.string("id") ?: return null
            return PlanTask(
                id = id,
                title = json.string("title").orEmpty(),
                estimatedTime = json.int("estimated_time"),
                displayOrder = json.int("display_order"),
                subtasks = json.objects("subtasks").mapNotNull(PlanSubtask::fromJson),
                settings = TaskSettings.fromJson(json.obj("settings")),
            )
        }
    }
}

/** A day of the catalogue's plan. */
data class PlanDay(
    val id: String,
    val dayNumber: Int,
    val title: String? = null,
    /** Null when the list was sent without them. */
    val tasks: List<PlanTask>? = null,
    val audioUrl: String? = null,
    val audioDurationMs: Int? = null,
    val thumbnailUrl: String? = null,
    val shareableImageUrl: String? = null,
    val videos: List<PlanVideo> = emptyList(),
    val lock: DayLock = DayLock.NONE,
) {
    val hasAudio: Boolean get() = !audioUrl.isNullOrBlank()

    fun withLock(lock: DayLock) = copy(lock = lock)

    fun toJson() = buildJsonObject {
        put("id", id)
        put("day_number", dayNumber)
        put("title", title)
        put("tasks", tasks?.let { JsonArray(it.map(PlanTask::toJson)) } ?: JsonNull)
        put("audio_url", audioUrl)
        put("audio_duration_ms", audioDurationMs)
        put("thumbnail_url", thumbnailUrl)
        put("shareable_image_url", shareableImageUrl)
        put("videos", JsonArray(videos.map(PlanVideo::toJson)))
        put("lock_mode", lock.mode?.wire)
        put("unlocks_at", lock.unlocksAt?.toString())
    }

    companion object {
        /** Null without an id or `day_number`. */
        fun fromJson(json: JsonObject): PlanDay? {
            val id = json.string("id") ?: return null
            val dayNumber = json.int("day_number") ?: return null
            return PlanDay(
                id = id,
                dayNumber = dayNumber,
                title = json.string("title"),
                tasks = (json["tasks"] as? JsonArray)?.let { json.objects("tasks").mapNotNull(PlanTask::fromJson) },
                audioUrl = json.string("audio_url"),
                audioDurationMs = json.int("audio_duration_ms"),
                thumbnailUrl = json.string("thumbnail_url"),
                shareableImageUrl = json.string("shareable_image_url"),
                videos = json.objects("videos").mapNotNull(PlanVideo::fromJson),
                lock = DayLock.fromJson(json),
            )
        }
    }
}

/** A subtask of the user's copy, with completion. */
data class UserSubtask(
    override val id: String,
    override val contentType: String,
    val isCompleted: Boolean = false,
    /** Empty for a TIMER without a note. */
    val content: String = "",
    val fields: SubtaskFields = SubtaskFields(),
) : PlanSubtaskContent {
    override val referenceId get() = fields.referenceId
    override val reference get() = fields.reference
    override val audioUrl get() = fields.audioUrl
    override val durationMs get() = fields.durationMs

    companion object {
        fun fromJson(json: JsonObject): UserSubtask? {
            val id = json.string("id") ?: return null
            return UserSubtask(id, json.string("content_type").orEmpty(), json.bool("is_completed") == true, json.string("content").orEmpty(), json.subtaskFields())
        }
    }
}

data class UserTask(
    val id: String,
    val title: String,
    val estimatedTime: Int? = null,
    val displayOrder: Int = 0,
    val isCompleted: Boolean = false,
    val subTasks: List<UserSubtask> = emptyList(),
    val settings: TaskSettings? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): UserTask? {
            val id = json.string("id") ?: return null
            return UserTask(
                id = id,
                title = json.string("title").orEmpty(),
                estimatedTime = json.int("estimated_time"),
                displayOrder = json.int("display_order") ?: 0,
                isCompleted = json.bool("is_completed") == true,
                subTasks = json.objects("sub_tasks").mapNotNull(UserSubtask::fromJson),
                settings = TaskSettings.fromJson(json.obj("settings")),
            )
        }
    }
}

/** A day of the user's plan, with completion (Flutter `UserPlanDayDetailResponse`). */
data class UserPlanDay(
    val id: String,
    val dayNumber: Int,
    val tasks: List<UserTask> = emptyList(),
    val isCompleted: Boolean = false,
    val audioUrl: String? = null,
    val audioDurationMs: Int? = null,
    val thumbnailUrl: String? = null,
    val shareableImageUrl: String? = null,
    val videos: List<PlanVideo> = emptyList(),
    val lock: DayLock = DayLock.NONE,
) {
    companion object {
        fun fromJson(json: JsonObject): UserPlanDay? {
            val id = json.string("id") ?: return null
            val dayNumber = json.int("day_number") ?: return null
            return UserPlanDay(
                id = id,
                dayNumber = dayNumber,
                tasks = json.objects("tasks").mapNotNull(UserTask::fromJson),
                isCompleted = json.bool("is_completed") == true,
                audioUrl = json.string("audio_url"),
                audioDurationMs = json.int("audio_duration_ms"),
                thumbnailUrl = json.string("thumbnail_url"),
                shareableImageUrl = json.string("shareable_image_url"),
                videos = json.objects("videos").mapNotNull(PlanVideo::fromJson),
                lock = DayLock.fromJson(json),
            )
        }
    }
}

/** `GET /users/me/plans/{id}/days/completion_status` as day number to completed. */
fun dayCompletionStatusOf(json: JsonObject): Map<Int, Boolean> =
    json.objects("days").mapNotNull { day -> day.int("day_number")?.let { it to (day.bool("is_completed") == true) } }.toMap()

/** The featured day on the home screen. */
data class FeaturedDay(val id: String, val dayNumber: Int, val tasks: List<FeaturedDayTask> = emptyList()) {
    companion object {
        fun fromJson(json: JsonObject): FeaturedDay? {
            val id = json.string("id") ?: return null
            return FeaturedDay(id, json.int("day_number") ?: 0, json.objects("tasks").mapNotNull(FeaturedDayTask::fromJson))
        }
    }
}

data class FeaturedDayTask(
    val id: String,
    val title: String,
    val estimatedTime: Int? = null,
    val displayOrder: Int = 0,
    val subtasks: List<FeaturedDaySubtask> = emptyList(),
) {
    companion object {
        fun fromJson(json: JsonObject): FeaturedDayTask? {
            val id = json.string("id") ?: return null
            return FeaturedDayTask(
                id = id,
                title = json.string("title").orEmpty(),
                estimatedTime = json.int("estimated_time"),
                displayOrder = json.int("display_order") ?: 0,
                subtasks = json.objects("subtasks").mapNotNull(FeaturedDaySubtask::fromJson),
            )
        }
    }
}

data class FeaturedDaySubtask(
    val id: String,
    val contentType: String,
    /** Empty for a TIMER without a note. */
    val content: String = "",
    val displayOrder: Int? = null,
    val durationMs: Int? = null,
) {
    val timerDurationMs: Int? get() = PlanContentTypes.validTimerDurationMs(contentType, durationMs)

    companion object {
        fun fromJson(json: JsonObject): FeaturedDaySubtask? {
            val id = json.string("id") ?: return null
            return FeaturedDaySubtask(id, json.string("content_type").orEmpty(), json.string("content").orEmpty(), json.int("display_order"), json.int("duration_ms"))
        }
    }
}
