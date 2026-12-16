package org.pecha.app.core.timer

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The model's parsing; Flutter's `preset_timer_test.dart` (labels) comes with C.4 step 10. */
class PresetTimerTest {
    private fun parse(text: String) = PresetTimer.fromJson(Json.parseToJsonElement(text).jsonObject)

    @Test
    fun `reads a v1 TimerDTO`() {
        val timer = parse(
            """{"id":"t-1","user_id":"u-1","group_id":null,"type":"user_created","name":"Study","description":"Desk",
               "duration":900000,"ambient_sound_id":"rain","bell_at_start":false,"bell_at_end":true,
               "parent_preset_id":"p-1","created_at":"2026-11-11T10:00:00Z","updated_at":null}""",
        )

        assertEquals(
            PresetTimer(
                id = "t-1",
                name = "Study",
                durationMs = 900000,
                userId = "u-1",
                type = PRESET_TIMER_TYPE_USER_CREATED,
                description = "Desk",
                ambientSoundId = "rain",
                bellAtStart = false,
                parentPresetId = "p-1",
                createdAt = Instant.parse("2026-11-11T10:00:00Z"),
            ),
            timer,
        )
        assertTrue(timer.isUserCreated)
        assertFalse(timer.isPreset)
        assertEquals(15, timer.durationMinutes)
    }

    @Test
    fun `missing fields fall back as in Flutter`() {
        val timer = parse("{}")

        assertEquals(PresetTimer(id = "", name = "", durationMs = 0), timer)
        assertTrue(timer.isPreset)
        assertTrue(timer.bellAtStart && timer.bellAtEnd)
    }
}
