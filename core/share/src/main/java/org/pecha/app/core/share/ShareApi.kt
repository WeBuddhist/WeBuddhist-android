package org.pecha.app.core.share

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Tag

/** `/share` endpoints (API v1). */
interface ShareApi {
    @POST("share")
    suspend fun shorten(@Body body: JsonObject): JsonObject

    @GET("share/count")
    suspend fun count(
        @Query("content_type") contentType: String,
        @Query("content_id") contentId: String,
        @Tag flags: RequestFlags,
    ): JsonObject

    /** Optional auth (`ProtectedRoutes`): sends the bearer when there is one. */
    @POST("share/track")
    suspend fun track(@Body body: JsonObject, @Tag flags: RequestFlags): JsonObject
}

/** Short links. Throws; [ShareUrlService] turns a failure into the long link. Flutter `ShareUrlRemoteDatasource`. */
class ShareUrlRemote(private val api: ShareApi) {
    /** `POST /share` with `{"url": …}`; the `shortUrl` it answers. */
    suspend fun shortenUrl(url: String): String {
        val response = api.shorten(buildJsonObject { put("url", url) })
        val short = (response["shortUrl"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        if (short.isNullOrEmpty()) throw ServerException("Missing or empty shortUrl in response")
        return short
    }
}

/** Share counts. Throws; [ShareCountService] turns a failure into null. Flutter `ShareCountRemoteDatasource`. */
class ShareCountRemote(
    private val api: ShareApi,
    /** Waits before each resend of a share that never left the phone. */
    private val retryDelaysMillis: List<Long> = listOf(1_000, 2_000, 4_000),
) {
    /** `GET /share/count`, past the GET cache. */
    suspend fun fetchCount(surface: ShareSurface, contentId: String): Int =
        parseCount(api.count(surface.key, contentId, RequestFlags(noCache = true)))

    /**
     * `POST /share/track`; the new count. Resent only when no connection
     * was made: after a timeout the server may have counted it, and a
     * guest's repeat would be counted again. The client's own retries are
     * off for it.
     */
    suspend fun trackShare(
        surface: ShareSurface,
        contentId: String,
        format: String? = null,
        platform: String? = null,
        channel: String? = null,
    ): Int {
        val body = buildJsonObject {
            put("content_type", surface.key)
            put("content_id", contentId)
            if (format != null) put("format", format)
            if (platform != null) put("platform", platform)
            if (channel != null) put("channel", channel)
        }
        var attempt = 0
        while (true) {
            try {
                return parseCount(api.track(body, RequestFlags(noRetry = true)))
            } catch (e: NetworkException) {
                if (!e.notSent || attempt >= retryDelaysMillis.size) throw e
            }
            delay(retryDelaysMillis[attempt++])
        }
    }

    private fun parseCount(data: JsonObject): Int =
        (data["share_count"] as? JsonPrimitive)?.intOrNull ?: throw ServerException("Missing share_count")
}
