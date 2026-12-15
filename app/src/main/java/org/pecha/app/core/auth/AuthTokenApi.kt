package org.pecha.app.core.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST

/** The backend answered a token call with an error status. */
class AuthApiException(
    val statusCode: Int,
    /** FastAPI's `detail` when it is text. */
    val detail: String?,
    /** The `Retry-After` of a 429, in seconds, when it gave seconds. */
    val retryAfterSeconds: Long? = null,
) : Exception("AuthApiException($statusCode): ${detail.orEmpty()}")

/** The exchange refused a new account because it has no first and last name yet. */
class ProfileNamesRequiredException : Exception("ProfileNamesRequiredException")

/** What `POST /auth/guest` answered: a guest's session. */
data class GuestSession(
    val userId: String,
    /** The call made the guest; false when the device key brought back one made before. */
    val isNew: Boolean,
    val tokens: SessionTokens,
    /** The guest's first name, when the backend sent it. */
    val name: String? = null,
)

/**
 * The backend calls that mint session tokens. They run on their own client,
 * without the auth and retry interceptors: a 401 here is an answer, not a
 * reason to refresh. Network failures are thrown as they are (IOException):
 * no answer is not a verdict. Ported from Flutter `AuthTokenApi`.
 */
interface AuthTokenApi {
    /** Swaps a fresh Firebase ID token for the backend's tokens. */
    suspend fun exchangeFirebaseToken(firebaseToken: String, firstName: String? = null, lastName: String? = null, guestToken: String? = null): SessionTokens

    /** Makes a guest for [deviceKey], or brings back the one it made before. */
    suspend fun loginGuest(deviceKey: String, name: String? = null): GuestSession

    /** A new access token for [refreshToken]. The refresh token itself is not renewed. */
    suspend fun refreshAccessToken(refreshToken: String): String

    companion object {
        const val GUEST_NAME_REQUIRED = "GUEST_NAME_REQUIRED"
        const val TOO_MANY_GUEST_SIGNUPS = "TOO_MANY_GUEST_SIGNUPS"
        const val ACCOUNT_TAKEN_DURING_SIGN_IN = "ACCOUNT_TAKEN_DURING_SIGN_IN"
    }
}

class RetrofitAuthTokenApi(retrofit: Retrofit) : AuthTokenApi {
    private interface Service {
        @POST("auth/firebase/exchange")
        suspend fun exchange(@Body body: JsonObject): Response<ResponseBody>

        @POST("auth/guest")
        suspend fun guest(@Body body: JsonObject): Response<ResponseBody>

        @POST("auth/refresh-token")
        suspend fun refresh(@Body body: JsonObject): Response<ResponseBody>
    }

    private val service = retrofit.create(Service::class.java)

    override suspend fun exchangeFirebaseToken(firebaseToken: String, firstName: String?, lastName: String?, guestToken: String?): SessionTokens {
        val first = firstName?.trim().orEmpty()
        val last = lastName?.trim().orEmpty()
        val response = service.exchange(
            buildJsonObject {
                put("firebase_token", firebaseToken)
                if (first.isNotEmpty()) put("first_name", first)
                if (last.isNotEmpty()) put("last_name", last)
                if (!guestToken.isNullOrEmpty()) put("guest_token", guestToken)
            },
        )
        val data = response.json()
        if (response.code() == 422 && data.detail()?.trim()?.lowercase() in NAMES_REQUIRED) throw ProfileNamesRequiredException()
        return tokensFrom(data)
    }

    override suspend fun loginGuest(deviceKey: String, name: String?): GuestSession {
        val trimmed = name?.trim().orEmpty()
        val response = service.guest(
            buildJsonObject {
                put("device_key", deviceKey)
                if (trimmed.isNotEmpty()) put("name", trimmed)
            },
        )
        val data = response.json()
        val userId = data.string("user_id")
        if (userId.isNullOrEmpty()) throw AuthApiException(200, "Guest response malformed")
        val userName = (data?.get("user") as? JsonObject).string("name")
        return GuestSession(
            userId = userId,
            isNew = (data?.get("is_new") as? JsonPrimitive)?.contentOrNull == "true",
            tokens = tokensFrom(data),
            name = userName?.ifEmpty { null },
        )
    }

    override suspend fun refreshAccessToken(refreshToken: String): String {
        val data = service.refresh(buildJsonObject { put("token", refreshToken) }).json()
        return data.string("access_token")?.ifEmpty { null } ?: throw AuthApiException(200, "Token response malformed")
    }

    /** The body of a 2xx; an [AuthApiException] for any other status. A 422 is left to the caller. */
    private fun Response<ResponseBody>.json(): JsonObject? {
        val text = (if (isSuccessful) body() else errorBody())?.use { it.string() }
        val data = text?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
        if (isSuccessful || code() == 422 && data.detail()?.trim()?.lowercase() in NAMES_REQUIRED) return data
        throw AuthApiException(code(), data.detail(), headers()["Retry-After"]?.trim()?.toLongOrNull())
    }

    private fun JsonObject?.detail(): String? = string("detail")

    private fun JsonObject?.string(key: String): String? = (this?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /** The session tokens of an exchange or guest response (`auth`). */
    private fun tokensFrom(data: JsonObject?): SessionTokens {
        val auth = data?.get("auth") as? JsonObject
        val access = auth.string("access_token")
        val refresh = auth.string("refresh_token")
        if (access.isNullOrEmpty() || refresh.isNullOrEmpty()) throw AuthApiException(200, "Token response malformed")
        return SessionTokens(access, refresh)
    }

    private companion object {
        /** 422 detail for a new account without names: Google and Apple, then phone. */
        val NAMES_REQUIRED = setOf(
            "first name and last name are required for a new profile",
            "first name and last name are required for a new phone profile",
        )
    }
}
