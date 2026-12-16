package org.pecha.app.core.timer

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The model's parsing, and Flutter's `preset_timer_test.dart` (WeBuddhist-app d3a07e671), all 12 tests. */
class PresetTimerTest {
    private fun parse(text: String) = PresetTimer.fromJson(Json.parseToJsonElement(text).jsonObject)

    // Parsing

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

    // Labels

    @Test
    fun `under one minute counts seconds, so it never reads 0 min`() {
        assertTrue(PresetTimer.labelsInSeconds(20_000))
        assertEquals("20 sec", PresetTimer.formatDisplayValue(20_000))
        assertEquals("59 sec", PresetTimer.formatDisplayValue(59_000))
        assertTrue(PresetTimer.hasUnitForMs(20_000))
        assertEquals(TimerDurationUnit.SECONDS, PresetTimer.durationPartsFromMs(20_000).single().unit)
    }

    @Test
    fun `whole minutes stay minute labels`() {
        assertFalse(PresetTimer.labelsInSeconds(60_000))
        assertEquals("1 min", PresetTimer.formatDisplayValue(60_000))
        assertTrue(PresetTimer.hasUnitForMs(60_000))
    }

    @Test
    fun `whole hours stay hour labels`() {
        assertEquals("2 hr", PresetTimer.formatDisplayValue(7_200_000))
        assertTrue(PresetTimer.hasUnitForMs(7_200_000))
        assertEquals(TimerDurationUnit.HOURS, PresetTimer.durationPartsFromMs(7_200_000).single().unit)
    }

    @Test
    fun `leftover seconds under an hour append sec to minutes`() {
        assertEquals("1min 29sec", PresetTimer.formatDisplayValue(89_000))
        assertFalse(PresetTimer.hasUnitForMs(89_000))
        assertEquals("1min 30sec", PresetTimer.formatDisplayValue(90_000))
        assertEquals("21min 34sec", PresetTimer.formatDisplayValue(1_294_000))
        assertEquals(
            listOf(TimerDurationPart(1, TimerDurationUnit.MINUTES), TimerDurationPart(29, TimerDurationUnit.SECONDS, compact = true)),
            PresetTimer.durationPartsFromMs(89_000),
        )
    }

    @Test
    fun `hours with leftover minutes and seconds use split units`() {
        assertEquals("1hr 24min", PresetTimer.formatDisplayValue(5_040_000))
        assertEquals("1hr 24min 23sec", PresetTimer.formatDisplayValue(5_063_000))
        assertEquals("1hr 5min 34sec", PresetTimer.formatDisplayValue(3_934_000))
        assertFalse(PresetTimer.hasUnitForMs(3_934_000))
        assertEquals(
            listOf(
                TimerDurationPart(1, TimerDurationUnit.HOURS),
                TimerDurationPart(24, TimerDurationUnit.MINUTES),
                TimerDurationPart(23, TimerDurationUnit.SECONDS, compact = true),
            ),
            PresetTimer.durationPartsFromMs(5_063_000),
        )
    }

    @Test
    fun `instance getters follow durationMs`() {
        val timer = PresetTimer(id = "t", name = "30 seconds", durationMs = 30_000)

        assertTrue(timer.displaysSeconds)
        assertTrue(timer.hasUnit)
        assertEquals("30 sec", timer.displayValue)
    }

    @Test
    fun `apiNameFromMs uses words for a single unit and short compound form`() {
        assertEquals("20 seconds", PresetTimer.apiNameFromMs(20_000))
        assertEquals("1 minutes", PresetTimer.apiNameFromMs(60_000))
        assertEquals("2 hours", PresetTimer.apiNameFromMs(7_200_000))
        assertEquals("1hr 24min 23sec", PresetTimer.apiNameFromMs(5_063_000))
    }

    // Same setup

    private fun timer(id: String, sound: String? = null, title: String? = null, durationMs: Int = 1_260_000) =
        PresetTimer(id = id, name = "Timer $id", durationMs = durationMs, ambientSoundId = sound, description = title)

    @Test
    fun `same duration with different sound is not a duplicate`() {
        assertFalse(timer("1", sound = "sound_1").sameSetup(timer("2", sound = "sound_2")))
    }

    @Test
    fun `blank sound matches null sound`() {
        assertTrue(timer("1").sameSetup(timer("2", sound = "  ")))
        assertTrue(timer("1").sameSetup(timer("3", sound = "")))
        assertTrue(timer("2", sound = "  ").sameSetup(timer("3", sound = "")))
    }

    @Test
    fun `same duration and same sound is duplicate`() {
        assertTrue(timer("1", sound = "sound_1").sameSetup(timer("2", sound = "sound_1")))
    }

    @Test
    fun `same duration and sound with different titles is not a duplicate`() {
        assertFalse(timer("1", title = "Morning", durationMs = 1_200_000).sameSetup(timer("2", title = "Evening", durationMs = 1_200_000)))
    }

    @Test
    fun `blank and null titles match, and titles are trimmed`() {
        assertTrue(timer("1").sameSetup(timer("2", title = "  ")))
        assertTrue(timer("3", title = " Morning ").sameSetup(timer("4", title = "Morning")))
    }
}
