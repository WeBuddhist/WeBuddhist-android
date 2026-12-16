package org.pecha.app.core.timer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The remote the test scripts: each call answers from its `on…` function and
 * is recorded in `calls` as `"name arg1 arg2"` before it answers. Throw from
 * a function to fail the call. The DAO keeps rows in memory.
 */

class FakeTimersRemote : TimersRemote {
    val calls = mutableListOf<String>()

    var onTimers: suspend (skip: Int, limit: Int) -> JsonObject = { _, _ -> JsonObject(mapOf("timers" to JsonArray(emptyList()))) }
    var onCreate: (name: String, description: String, durationMs: Int, ambientSoundId: String?) -> JsonObject = { name, description, durationMs, sound ->
        timerJson("new", name, durationMs, description, sound)
    }
    var onUpdate: (timerId: String, name: String, description: String, durationMs: Int, ambientSoundId: String?) -> JsonObject =
        { id, name, description, durationMs, sound -> timerJson(id, name, durationMs, description, sound) }
    var onDelete: (timerId: String) -> Unit = {}
    var onStop: (timerId: String, durationMs: Int) -> Unit = { _, _ -> }
    var onAmbientSounds: () -> List<AmbientSound> = { emptyList() }

    override suspend fun timersJson(skip: Int, limit: Int): JsonObject {
        calls += "timers $skip $limit"
        return onTimers(skip, limit)
    }

    override suspend fun createUserTimer(name: String, description: String, durationMs: Int, ambientSoundId: String?): JsonObject {
        calls += "create $name $description $durationMs $ambientSoundId"
        return onCreate(name, description, durationMs, ambientSoundId)
    }

    override suspend fun updateUserTimer(timerId: String, name: String, description: String, durationMs: Int, ambientSoundId: String?): JsonObject {
        calls += "update $timerId $name $description $durationMs $ambientSoundId"
        return onUpdate(timerId, name, description, durationMs, ambientSoundId)
    }

    override suspend fun deleteUserTimer(timerId: String) {
        calls += "delete $timerId"
        onDelete(timerId)
    }

    override suspend fun stopUserTimer(timerId: String, durationMs: Int) {
        calls += "stop $timerId $durationMs"
        onStop(timerId, durationMs)
    }

    override suspend fun ambientSounds(): List<AmbientSound> {
        calls += "ambientSounds"
        return onAmbientSounds()
    }

    companion object {
        /** A user-created timer row as the API sends it. */
        fun timerJson(
            id: String,
            name: String = "20 minutes",
            durationMs: Int = 1_200_000,
            description: String? = null,
            ambientSoundId: String? = null,
            type: String = PRESET_TIMER_TYPE_USER_CREATED,
        ) = JsonObject(
            buildMap {
                put("id", JsonPrimitive(id))
                put("name", JsonPrimitive(name))
                put("duration", JsonPrimitive(durationMs))
                put("type", JsonPrimitive(type))
                description?.let { put("description", JsonPrimitive(it)) }
                ambientSoundId?.let { put("ambient_sound_id", JsonPrimitive(it)) }
            },
        )

        fun page(vararg timers: JsonObject) = JsonObject(mapOf("timers" to JsonArray(timers.toList())))
    }
}

class FakePendingTimerStopDao : PendingTimerStopDao {
    val rows = mutableListOf<PendingTimerStopRow>()
    private var nextId = 1L

    override suspend fun forUser(userId: String) = rows.filter { it.userId == userId }.sortedBy { it.id }

    override suspend fun insert(row: PendingTimerStopRow): Long {
        val id = nextId++
        rows += row.copy(id = id)
        return id
    }

    override suspend fun delete(id: Long) {
        rows.removeAll { it.id == id }
    }
}
