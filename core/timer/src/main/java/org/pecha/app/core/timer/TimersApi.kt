package org.pecha.app.core.timer

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/*
 * Timer endpoints on v1, as Flutter's `TimersRemoteDatasource` and
 * `AmbientSoundsRemoteDatasource` call them (WeBuddhist-app d3a07e671).
 */
interface TimersV1Api {
    @GET("timers")
    suspend fun timers(@Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    @POST("timers/user")
    suspend fun createUserTimer(@Body body: JsonObject, @Tag flags: RequestFlags): JsonObject

    @PUT("timers/user/{timerId}")
    suspend fun updateUserTimer(@Path("timerId") timerId: String, @Body body: JsonObject): JsonObject

    @DELETE("timers/user/{timerId}")
    suspend fun deleteUserTimer(@Path("timerId") timerId: String)

    @POST("timers/user/timer_stop")
    suspend fun stopUserTimer(@Body body: JsonObject)

    @GET("ambient-sounds")
    suspend fun ambientSounds(): JsonObject
}

interface TimersRemote {
    /** One page of the preset and user timers, as served (`{"timers": [...]}`). */
    suspend fun timersJson(skip: Int, limit: Int): JsonObject

    /** Creates a timer; never retried, so it cannot be made twice. Group and parent preset are never sent. */
    suspend fun createUserTimer(name: String, description: String, durationMs: Int, ambientSoundId: String?): JsonObject

    /** Sends the fields the user can change; an empty [description] clears the title and a null sound clears the sound. */
    suspend fun updateUserTimer(timerId: String, name: String, description: String, durationMs: Int, ambientSoundId: String?): JsonObject

    suspend fun deleteUserTimer(timerId: String)

    /** Records a finished session of [durationMs]. */
    suspend fun stopUserTimer(timerId: String, durationMs: Int)

    suspend fun ambientSounds(): List<AmbientSound>
}

class ApiTimersRemote(private val v1: TimersV1Api) : TimersRemote {
    override suspend fun timersJson(skip: Int, limit: Int) = v1.timers(skip, limit, RequestFlags(noCache = true))

    override suspend fun createUserTimer(name: String, description: String, durationMs: Int, ambientSoundId: String?) =
        v1.createUserTimer(
            buildJsonObject {
                put("name", name)
                put("description", description)
                put("duration", durationMs)
                put("ambient_sound_id", ambientSoundId)
                // Always on; the backend defaults them to true as well.
                put("bell_at_start", true)
                put("bell_at_end", true)
            },
            RequestFlags(noRetry = true),
        )

    override suspend fun updateUserTimer(timerId: String, name: String, description: String, durationMs: Int, ambientSoundId: String?) =
        v1.updateUserTimer(
            timerId,
            buildJsonObject {
                put("name", name)
                put("description", description)
                put("duration", durationMs)
                put("ambient_sound_id", ambientSoundId)
            },
        )

    override suspend fun deleteUserTimer(timerId: String) = v1.deleteUserTimer(timerId)

    override suspend fun stopUserTimer(timerId: String, durationMs: Int) =
        v1.stopUserTimer(
            buildJsonObject {
                put("timer_id", timerId)
                put("duration", durationMs)
            },
        )

    override suspend fun ambientSounds() = AmbientSound.listOf(v1.ambientSounds())
}
