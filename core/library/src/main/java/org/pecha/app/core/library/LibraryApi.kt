package org.pecha.app.core.library

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/*
 * The library (texts) API, `/v2` on `@LibraryApi` (`LIBRARY_API_URL`,
 * `X-API-Key`), as Flutter's `LibraryRemoteDatasource` calls it
 * (WeBuddhist-app 19a2d0e2a). Paths are relative: the dev base ends in
 * `/api`. A list `@Query` is sent as repeated keys; a null one is left out.
 */
interface LibraryV2Api {
    @GET("v2/texts")
    suspend fun texts(
        @Query("language") language: String?,
        @Query("title") title: String?,
        @Query("tag_id") tagGroups: List<String>,
        @Query("license") licenses: List<String>,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("v2/texts/{textId}")
    suspend fun text(@Path("textId") textId: String): JsonObject

    @GET("v2/editions/{editionId}")
    suspend fun edition(@Path("editionId") editionId: String): JsonObject

    @GET("v2/editions/{editionId}/transliterations")
    suspend fun transliterations(@Path("editionId") editionId: String): JsonArray

    @GET("v2/editions/{editionId}/segmentation/segments")
    suspend fun editionSegments(@Path("editionId") editionId: String, @Query("limit") limit: Int, @Query("offset") offset: Int): JsonObject

    /** A bare JSON string. */
    @GET("v2/editions/{editionId}/content")
    suspend fun editionContent(
        @Path("editionId") editionId: String,
        @Query("span_start") spanStart: Int,
        @Query("span_end") spanEnd: Int,
    ): JsonElement

    @GET("v2/editions/{sourceEditionId}/alignments/{targetEditionId}")
    suspend fun alignments(
        @Path("sourceEditionId") sourceEditionId: String,
        @Path("targetEditionId") targetEditionId: String,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): JsonObject

    @GET("v2/editions/{editionId}/table-of-contents")
    suspend fun tableOfContents(@Path("editionId") editionId: String): JsonArray

    @GET("v2/editions/{editionId}/yigchungs")
    suspend fun yigchungs(@Path("editionId") editionId: String): JsonArray

    @GET("v2/segments/{segmentId}")
    suspend fun segment(@Path("segmentId") segmentId: String): JsonObject

    @GET("v2/segments/{segmentId}/related")
    suspend fun relatedSegments(
        @Path("segmentId") segmentId: String,
        @Query("license") licenses: List<String>,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): JsonObject

    /** A bare JSON string. */
    @GET("v2/segments/{segmentId}/content")
    suspend fun segmentContent(@Path("segmentId") segmentId: String): JsonElement

    @GET("v2/languages")
    suspend fun languages(): JsonArray

    @GET("v2/editions/{editionId}/recordings")
    suspend fun editionRecordings(@Path("editionId") editionId: String): JsonArray

    @GET("v2/texts/{textId}/audios")
    suspend fun textAudios(@Path("textId") textId: String): JsonArray

    @GET("v2/audios/{audioId}/recordings")
    suspend fun audioRecordings(@Path("audioId") audioId: String): JsonArray

    /** `{url, expires_at}`: the path the library spec serves. */
    @GET("v2/recordings/{recordingId}/content/url")
    suspend fun recordingContentUrl(@Path("recordingId") recordingId: String, @Tag flags: RequestFlags): JsonObject

    /** `{url, expires_in}`: the path Flutter calls, not in the spec; the fallback. */
    @GET("v2/recordings/{recordingId}/audio-url")
    suspend fun recordingAudioUrl(@Path("recordingId") recordingId: String, @Tag flags: RequestFlags): JsonObject

    @GET("v2/content-search")
    suspend fun searchContent(
        @Query("query") query: String,
        @Query("search_type") searchType: String,
        @Query("limit") limit: Int,
        @Query("text_id") textId: String?,
        @Query("edition_id") editionId: String?,
    ): JsonArray
}
