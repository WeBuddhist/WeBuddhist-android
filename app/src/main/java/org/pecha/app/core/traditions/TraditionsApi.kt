package org.pecha.app.core.traditions

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** The tradition endpoints (v1), as Flutter's `OnboardingRemoteDatasource` calls them. */
interface TraditionsApi {
    /** The public catalogue, with each tradition's library tag. No auth needed. */
    @GET("traditions")
    suspend fun catalog(): JsonObject

    @GET("users/me/traditions")
    suspend fun userTraditions(@Query("language") language: String): JsonObject

    /** `{tradition_code}`; see [saveBody]. */
    @POST("users/me/traditions")
    suspend fun save(@Body body: JsonObject): JsonObject

    @DELETE("users/me/traditions/{id}")
    suspend fun delete(@Path("id") userTraditionId: String)

    /** The onboarding step's copy and options. */
    @GET("users/me/traditions/onboarding")
    suspend fun onboardingPaths(@Query("language") language: String): JsonObject

    companion object {
        fun saveBody(code: String): JsonObject = buildJsonObject { put("tradition_code", code) }
    }
}

/** What [UserTraditions] needs from the backend: parsed, throwing on failure. */
interface TraditionsRemote {
    suspend fun catalog(): List<Tradition>

    suspend fun userTraditions(language: String): List<UserTradition>

    suspend fun save(code: String)

    suspend fun delete(userTraditionId: String)

    suspend fun onboardingPaths(language: String): List<TraditionPath>
}

class ApiTraditionsRemote(private val api: TraditionsApi) : TraditionsRemote {
    override suspend fun catalog() = parseTraditionCatalog(api.catalog())

    override suspend fun userTraditions(language: String) = parseUserTraditions(api.userTraditions(language))

    override suspend fun save(code: String) {
        api.save(TraditionsApi.saveBody(code))
    }

    override suspend fun delete(userTraditionId: String) = api.delete(userTraditionId)

    override suspend fun onboardingPaths(language: String) = parseTraditionPaths(api.onboardingPaths(language))
}
