package org.pecha.app.core.reader

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.string
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.Tag

/*
 * The signed-in user's settings on the server, as far as the reader sync
 * needs them. Ported from Flutter
 * `reader/data/datasource/user_settings_remote_datasource.dart`
 * (WeBuddhist-app 19a2d0e2a); checked against the v1 spec (`UserSettingsDTO`,
 * `UpdateUserSettingsRequest`).
 */

/** What `/users/me/settings` holds, as far as the reader sync needs it. */
data class UserSettingsResponse(
    /** Uppercase API code, e.g. `BO`; null when the response has none. */
    val contentLanguage: String?,
    val preferences: JsonObject,
) {
    companion object {
        fun fromJson(json: JsonObject) = UserSettingsResponse(
            contentLanguage = json.string("content_language"),
            preferences = json.obj("preferences") ?: JsonObject(emptyMap()),
        )
    }
}

interface UserSettingsApi {
    @GET("users/me/settings")
    suspend fun fetch(@Tag flags: RequestFlags): JsonElement

    @PATCH("users/me/settings")
    suspend fun patch(@Body body: JsonObject): JsonElement
}

/**
 * PATCH merges `preferences` by top-level key: a key sent replaces the stored
 * value whole, a key sent as null is deleted, and a key not sent is kept.
 * Throws; the sync catches.
 */
interface UserSettingsRemote {
    suspend fun fetch(): UserSettingsResponse

    suspend fun patchPreferences(preferences: JsonObject): UserSettingsResponse
}

class ApiUserSettingsRemote(private val api: UserSettingsApi) : UserSettingsRemote {
    override suspend fun fetch() = parse(api.fetch(RequestFlags(noCache = true)))

    override suspend fun patchPreferences(preferences: JsonObject) = parse(api.patch(buildJsonObject { put("preferences", preferences) }))

    private fun parse(json: JsonElement): UserSettingsResponse =
        UserSettingsResponse.fromJson(json as? JsonObject ?: throw IllegalStateException("Unexpected user settings response"))
}
