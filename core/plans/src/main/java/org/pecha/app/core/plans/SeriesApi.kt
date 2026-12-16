package org.pecha.app.core.plans

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.error.AuthenticationException
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.json.int
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/*
 * Series endpoints on `@ApiV1`, as Flutter's `SeriesRemoteDatasource` calls
 * them (WeBuddhist-app d3a07e671).
 */
interface SeriesV1Api {
    @GET("series/featured")
    suspend fun featured(@Query("language") language: String, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonObject

    @GET("series")
    suspend fun series(
        @Query("language") language: String,
        @Query("skip") skip: Int?,
        @Query("limit") limit: Int?,
        @Query("search") search: String?,
        @Query("include_private_joined") includePrivateJoined: Boolean?,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("series/{seriesId}")
    suspend fun seriesById(@Path("seriesId") seriesId: String, @Query("language") language: String, @Tag flags: RequestFlags): JsonObject

    @POST("users/me/series")
    suspend fun enroll(@Body body: JsonObject)

    @GET("users/me/series")
    suspend fun enrollments(@Query("skip") skip: Int, @Query("limit") limit: Int, @Tag flags: RequestFlags): JsonElement
}

/** Series as served: the repository stores exactly what came. */
interface SeriesRemote {
    suspend fun featured(language: String, limit: Int): JsonObject

    /** The unpaged list (the server's default page, as Flutter's `fetchSeriesList`). */
    suspend fun seriesList(language: String): JsonObject

    suspend fun seriesPage(query: SeriesQuery): JsonObject

    suspend fun seriesById(seriesId: String, language: String): JsonObject

    /**
     * Already enrolled (409) counts as done. A 403 to a request sent
     * without a token is an [AuthenticationException]: a session problem,
     * so a queued enrolment stays queued. Any other 403 is a refusal.
     */
    suspend fun enroll(seriesId: String, groupId: String? = null)

    /** Every series id the user is enrolled in, all pages read. */
    suspend fun enrolledSeriesIds(): Set<String>
}

private val FRESH = RequestFlags(noCache = true)

class ApiSeriesRemote(private val v1: SeriesV1Api) : SeriesRemote {
    override suspend fun featured(language: String, limit: Int) = v1.featured(language, limit, FRESH)

    override suspend fun seriesList(language: String) = v1.series(language, null, null, null, null, FRESH)

    override suspend fun seriesPage(query: SeriesQuery) = v1.series(
        language = query.language,
        skip = query.skip,
        limit = query.limit,
        search = query.search?.trim()?.ifEmpty { null },
        includePrivateJoined = query.includePrivateJoined.takeIf { it },
        flags = FRESH,
    )

    override suspend fun seriesById(seriesId: String, language: String) = v1.seriesById(seriesId, language, FRESH)

    override suspend fun enroll(seriesId: String, groupId: String?) {
        try {
            v1.enroll(
                buildJsonObject {
                    put("series_id", seriesId)
                    groupId?.ifEmpty { null }?.let { put("group_id", it) }
                },
            )
        } catch (e: ValidationException) {
            if (e.statusCode != 409) throw e
        } catch (e: AuthorizationException) {
            if (!e.sentWithBearer) throw AuthenticationException("Unauthorized")
            throw e
        }
    }

    override suspend fun enrolledSeriesIds(): Set<String> {
        val ids = LinkedHashSet<String>()
        var skip = 0
        while (true) {
            val page = v1.enrollments(skip, ENROLLMENTS_PAGE, FRESH)
            val rows = enrolledSeriesIdsOf(page)
            ids += rows
            val total = (page as? JsonObject)?.int("total")
            skip += ENROLLMENTS_PAGE
            // A bare list, a short page or the last of `total` ends it; so does a page with nothing new.
            if (page !is JsonObject || rows.size < ENROLLMENTS_PAGE || (total != null && skip >= total) || skip >= MAX_ENROLLMENTS) return ids
        }
    }

    private companion object {
        /** The endpoint's largest page. */
        const val ENROLLMENTS_PAGE = 50

        /** Stops a server that ignores `skip` from looping forever. */
        const val MAX_ENROLLMENTS = 1_000
    }
}
