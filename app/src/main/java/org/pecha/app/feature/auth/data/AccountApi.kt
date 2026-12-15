package org.pecha.app.feature.auth.data

import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST

/** The signed-in account's own endpoints (v1). Errors arrive as `AppException`s from the client. */
interface AccountApi {
    /** `GET /users/info`: the profile. */
    @GET("users/info")
    suspend fun userInfo(): JsonObject

    /** `DELETE /users/info`: deletes the account for good (204). */
    @DELETE("users/info")
    suspend fun deleteAccount(): Response<Unit>

    /** `POST /auth/firebase-token`: a Firebase custom token for live updates (`{token, uid}`); 503 when Firebase is off there. */
    @POST("auth/firebase-token")
    suspend fun firebaseToken(): JsonObject
}
