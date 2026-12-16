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
 * `timer/domain/entities/preset_timer.dart` (WeBuddhist-app d3a07e671);
 * the label helpers come with the timer repository (C.4 step 10).
 * Checked against v1 `TimerDTO`.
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

    companion object {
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
