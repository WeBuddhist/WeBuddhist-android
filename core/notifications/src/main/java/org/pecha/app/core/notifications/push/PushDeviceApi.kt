package org.pecha.app.core.notifications.push

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.pecha.app.core.error.NotFoundFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.POST
import retrofit2.http.Path

/** v1, on `@ApiV1`. The backend keys the device on the bearer, so no profile data is sent. */
interface PushDeviceApi {
    /** `RegisterPushDeviceRequest` → 201 `PushDeviceTokenDTO`. An upsert: the same `device_id` updates its record. */
    @POST("users/me/push-devices")
    suspend fun register(@Body body: JsonObject): JsonObject

    /** 204. */
    @DELETE("users/me/push-devices/{id}")
    suspend fun unregister(@Path("id") id: String)
}

/** The backend side of push registration. Fakes implement it in tests. Flutter `PushMessagingRepository`'s register calls. */
interface PushDeviceRemote {
    /**
     * Registers [token] for the signed-in user. [preferences] are the toggles
     * the backend gates push on. The backend's id for the registration, which
     * [unregister] needs later; null when it sent none.
     */
    suspend fun register(token: String, deviceId: String, preferences: Map<String, Boolean>): Outcome<String?>

    /** Removes registration [id]. One the backend no longer has counts as removed. */
    suspend fun unregister(id: String): Outcome<Unit>
}

class ApiPushDeviceRemote(private val api: PushDeviceApi) : PushDeviceRemote {
    override suspend fun register(token: String, deviceId: String, preferences: Map<String, Boolean>): Outcome<String?> =
        outcome("registerDeviceToken") {
            val response = api.register(registerBody(token, deviceId, preferences))
            (response["id"] as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }
        }

    override suspend fun unregister(id: String): Outcome<Unit> =
        when (val result = outcome("unregisterDeviceToken") { api.unregister(id) }) {
            // Already gone, or not ours after a re-login: no pushes reach this registration either way.
            is Outcome.Error -> if (result.failure is NotFoundFailure) Outcome.Success(Unit) else result
            is Outcome.Success -> result
        }

    companion object {
        /**
         * The request body. `platform` is exactly `ANDROID`. `notification_preferences`
         * is not in the OpenAPI spec, but Flutter sends it and the backend gates
         * plan and series pushes on it, so it is sent the same way.
         */
        fun registerBody(token: String, deviceId: String, preferences: Map<String, Boolean>) = buildJsonObject {
            put("token", token)
            put("platform", "ANDROID")
            put("device_id", deviceId)
            putJsonObject("notification_preferences") { preferences.forEach { (k, v) -> put(k, v) } }
        }
    }
}
