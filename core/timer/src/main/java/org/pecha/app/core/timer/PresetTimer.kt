package org.pecha.app.core.timer

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.string

/*
 * A saved timer: a stock preset or one the user made. Ported from Flutter
 * `timer/data/models/preset_timer_model.dart` and
 * `timer/domain/entities/preset_timer.dart` (WeBuddhist-app d3a07e671),
 * with its duration labels and duplicate rule. Checked against v1
 * `TimerDTO`.
 */

/** `type` of a stock preset (the "Preset timers" grid). */
const val PRESET_TIMER_TYPE_PRESET = "preset"

/** `type` of a timer the user made (`POST /timers/user`, "Your timers"). */
const val PRESET_TIMER_TYPE_USER_CREATED = "user_created"

data class PresetTimer(
    val id: String,
    val name: String,
    val durationMs: Int,
    /** Owner, on user-created timers. */
    val userId: String? = null,
    val groupId: String? = null,
    /** Kept as the raw string: the backend may add types. */
    val type: String = PRESET_TIMER_TYPE_PRESET,
    val description: String? = null,
    val ambientSoundId: String? = null,
    val bellAtStart: Boolean = true,
    val bellAtEnd: Boolean = true,
    /** The preset this timer was made from. */
    val parentPresetId: String? = null,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
) {
    val isPreset: Boolean get() = type == PRESET_TIMER_TYPE_PRESET

    val isUserCreated: Boolean get() = type == PRESET_TIMER_TYPE_USER_CREATED

    val durationMinutes: Int get() = durationMs / 60_000

    /** See [labelsInSeconds]. */
    val displaysSeconds: Boolean get() = labelsInSeconds(durationMs)

    /** See [formatDisplayValue]. */
    val displayValue: String get() = formatDisplayValue(durationMs)

    /** See [durationPartsFromMs]. */
    val durationParts: List<TimerDurationPart> get() = durationPartsFromMs(durationMs)

    /** See [hasUnitForMs]. */
    val hasUnit: Boolean get() = hasUnitForMs(durationMs)

    /**
     * Same duration, ambient sound and title. A blank sound or title equals
     * none, and titles are trimmed: two untitled timers of one length and
     * sound match, "Morning" and "Evening" do not.
     */
    fun sameSetup(other: PresetTimer): Boolean {
        fun norm(value: String?) = value?.trim().orEmpty()
        return durationMs == other.durationMs &&
            norm(ambientSoundId) == norm(other.ambientSoundId) &&
            norm(description) == norm(other.description)
    }

    companion object {
        /** English short hours unit, for the API `name` and tests; screens pass the localized `timer_duration_hr`. */
        const val HOURS_UNIT = "hr"

        /** Labels count seconds below one minute, where minutes would read "0 min". */
        fun labelsInSeconds(durationMs: Int): Boolean = durationMs < 60_000

        /**
         * Hours, minutes and leftover seconds of the whole seconds, as the
         * duration picker reads its wheels. Zero units are left out
         * (`1hr 23sec`, not `1hr 0min 23sec`).
         */
        fun durationPartsFromMs(durationMs: Int): List<TimerDurationPart> {
            val totalSeconds = durationMs / 1000
            if (totalSeconds < 60) return listOf(TimerDurationPart(totalSeconds, TimerDurationUnit.SECONDS))
            val hours = totalSeconds / 3600
            val minutes = totalSeconds % 3600 / 60
            val seconds = totalSeconds % 60
            return buildList {
                if (hours > 0) add(TimerDurationPart(hours, TimerDurationUnit.HOURS))
                if (minutes > 0) add(TimerDurationPart(minutes, TimerDurationUnit.MINUTES))
                if (seconds > 0) add(TimerDurationPart(seconds, TimerDurationUnit.SECONDS, compact = isNotEmpty()))
            }
        }

        /** English short units, for tests and callers without strings: `20 sec`, `1 min`, `2 hr`, `1hr 24min 23sec`. */
        fun formatDisplayValue(durationMs: Int): String = formatLabel(durationMs, HOURS_UNIT, "min", "sec")

        /** One unit keeps a space (`1 min`); a compound label joins each number to its unit (`1hr 24min 23sec`). */
        fun formatLabel(durationMs: Int, hours: String, minutes: String, seconds: String): String {
            val parts = durationPartsFromMs(durationMs)
            val compound = parts.size > 1
            return parts.joinToString(" ") { part ->
                val unit = when (part.unit) {
                    TimerDurationUnit.HOURS -> hours
                    TimerDurationUnit.MINUTES -> minutes
                    TimerDurationUnit.SECONDS -> seconds
                }
                if (compound) "${part.value}$unit" else "${part.value} $unit"
            }
        }

        /** The API `name` for a duration: `20 seconds`, `21 minutes`, `2 hours`, or the short compound `1hr 24min 23sec`. */
        fun apiNameFromMs(durationMs: Int): String {
            val part = durationPartsFromMs(durationMs).singleOrNull() ?: return formatDisplayValue(durationMs)
            return when (part.unit) {
                TimerDurationUnit.SECONDS -> "${part.value} seconds"
                TimerDurationUnit.MINUTES -> "${part.value} minutes"
                TimerDurationUnit.HOURS -> "${part.value} hours"
            }
        }

        /** One unit only: seconds under a minute, or whole minutes or hours. Compound labels leave the trailing unit out. */
        fun hasUnitForMs(durationMs: Int): Boolean = durationPartsFromMs(durationMs).size == 1

        /** Missing fields fall back as in Flutter: empty id and name, 0 ms, both bells on. */
        fun fromJson(json: JsonObject) = PresetTimer(
            id = json.string("id").orEmpty(),
            name = json.string("name").orEmpty(),
            durationMs = json.int("duration") ?: 0,
            userId = json.string("user_id"),
            groupId = json.string("group_id"),
            type = json.string("type") ?: PRESET_TIMER_TYPE_PRESET,
            description = json.string("description"),
            ambientSoundId = json.string("ambient_sound_id"),
            bellAtStart = json.bool("bell_at_start") ?: true,
            bellAtEnd = json.bool("bell_at_end") ?: true,
            parentPresetId = json.string("parent_preset_id"),
            createdAt = json.instant("created_at"),
            updatedAt = json.instant("updated_at"),
        )
    }
}

enum class TimerDurationUnit { HOURS, MINUTES, SECONDS }

/** One run of a timer label; [compact] for leftover seconds after hours or minutes, drawn smaller. */
data class TimerDurationPart(val value: Int, val unit: TimerDurationUnit, val compact: Boolean = false)
