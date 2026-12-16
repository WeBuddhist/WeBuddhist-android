package org.pecha.app.core.mala

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.network.RequestFlags
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Tag

/*
 * Mala endpoints, as Flutter's `MalaRemoteDataSource`,
 * `MalaAppearanceRemoteDataSource` and `SpaceMantraRemoteDatasource` call
 * them (WeBuddhist-app d3a07e671): the user's counts on v1, the catalogue,
 * appearance and a space's malas on v2. A null `@Query` is left out.
 */
interface MalaV1Api {
    @GET("accumulators/{accumulatorId}/groups")
    suspend fun accumulatorGroups(
        @Path("accumulatorId") accumulatorId: String,
        @Query("joined_only") joinedOnly: Boolean,
        @Query("language") language: String?,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("accumulators/{parentId}")
    suspend fun accumulatorDetail(@Path("parentId") parentId: String, @Tag flags: RequestFlags): JsonObject

    @POST("accumulators/user")
    suspend fun createUserAccumulator(@Body body: JsonObject): JsonObject

    @PUT("accumulators/user/{accumulatorId}")
    suspend fun updateUserAccumulator(@Path("accumulatorId") accumulatorId: String, @Body body: JsonObject): JsonObject

    @DELETE("accumulators/user/{accumulatorId}")
    suspend fun deleteUserAccumulator(@Path("accumulatorId") accumulatorId: String)

    @POST("group-accumulators/{groupAccumulatorId}")
    suspend fun submitGroupCount(@Path("groupAccumulatorId") groupAccumulatorId: String, @Body body: JsonObject)

    @DELETE("group-accumulators/{groupAccumulatorId}")
    suspend fun deleteGroupAccumulator(@Path("groupAccumulatorId") groupAccumulatorId: String)
}

interface MalaV2Api {
    @GET("accumulations")
    suspend fun accumulations(
        @Query("owner_type") ownerType: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("language") language: String?,
        @Query("search") search: String?,
        @Query("show_recitations") showRecitations: Boolean?,
        @Tag flags: RequestFlags,
    ): JsonObject

    @GET("mantras/{mantraId}/images")
    suspend fun deityImages(@Path("mantraId") mantraId: String): JsonObject

    @GET("mala-skins")
    suspend fun malaSkins(@Query("owner_type") ownerType: String?, @Query("owner_id") ownerId: String?): JsonObject

    @GET("users/me/mantras/{mantraId}/appearance")
    suspend fun appearance(@Path("mantraId") mantraId: String): JsonObject

    @PATCH("users/me/mantras/{mantraId}/appearance")
    suspend fun updateAppearance(@Path("mantraId") mantraId: String, @Body body: JsonObject): JsonObject

    @GET("mantras")
    suspend fun mantras(@Query("owner_type") ownerType: String?, @Query("owner_id") ownerId: String?): JsonElement

    @Multipart
    @POST("spaces/{spaceId}/mala-requests/images")
    suspend fun uploadRequestImage(@Path("spaceId") spaceId: String, @Part file: MultipartBody.Part): JsonObject

    @POST("spaces/{spaceId}/mala-requests")
    suspend fun createRequest(@Path("spaceId") spaceId: String, @Body body: JsonObject, @Tag flags: RequestFlags): JsonObject

    @GET("spaces/{spaceId}/mala-requests")
    suspend fun requests(
        @Path("spaceId") spaceId: String,
        @Query("status") status: String,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
    ): JsonObject
}

/** The catalogue and the user's counts. */
interface MalaRemote {
    /**
     * Every preset, all pages read, as one `{"accumulators", "total",
     * "last_used_id"}` body for the store. [language] localizes the mantras;
     * a blank [search] is left out; [includeRecitations] adds the
     * text-linked presets; [allTraditions] reads without the token, since
     * signed in the backend lists only the user's saved traditions.
     */
    suspend fun presetsJson(
        language: String? = null,
        search: String? = null,
        includeRecitations: Boolean = false,
        allTraditions: Boolean = false,
    ): JsonObject

    /** The space accumulations built on a preset, as served (`{"groups": [...]}`). */
    suspend fun accumulatorGroupsJson(accumulatorId: String, joinedOnly: Boolean = false, language: String? = null): JsonObject

    /** The user's detail for a preset, or null when they have no accumulator for it yet (404). */
    suspend fun accumulatorDetail(parentId: String): JsonObject?

    /** Creates the user's accumulator for a preset, on the first sync after counting starts. */
    suspend fun createUserAccumulator(parentId: String): MalaCount

    /** Sends the absolute lifetime total. */
    suspend fun updateUserAccumulator(accumulatorId: String, currentCount: Int): MalaCount

    /** Resets the user's count; the server keeps the history. */
    suspend fun deleteUserAccumulator(accumulatorId: String)

    /** Sends the absolute count for a space accumulation ([groupAccumulatorId], not the space's id). */
    suspend fun submitGroupCount(groupAccumulatorId: String, currentCount: Int)

    /** Resets the user's count in a space accumulation; the server keeps the history. */
    suspend fun deleteGroupAccumulator(groupAccumulatorId: String)
}

/** Bead skins and deity pictures, and what the user picked. */
interface MalaAppearanceRemote {
    suspend fun deityImages(mantraId: String): List<MalaImageOption>

    /** The platform's skins, or with [spaceId] the ones that space added. */
    suspend fun skins(spaceId: String? = null): List<MalaSkin>

    suspend fun appearance(mantraId: String): MantraAppearance

    /** Sends only the fields given; a pick with a null id goes back to the default. */
    suspend fun updateAppearance(mantraId: String, deityImage: AppearancePick? = null, malaSkin: AppearancePick? = null): MantraAppearance
}

/** A space's own malas and its mala requests. */
interface SpaceMantraRemote {
    /** The space's mantras, the platform's included (see [platformMantraIds]). Members only. */
    suspend fun spaceMantras(spaceId: String): List<SpaceMantra>

    /** The platform's own mantra ids, to take out of [spaceMantras]: the answer has no owner field to tell them apart. */
    suspend fun platformMantraIds(): Set<String>

    /** Uploads a background picture (JPG, PNG or WebP, up to 5 MB) and returns its key. */
    suspend fun uploadRequestImage(spaceId: String, bytes: ByteArray, fileName: String, mimeType: String): String

    /** Sends a request; never retried, so the team cannot get it twice. Owners, admins and authors only. */
    suspend fun createRequest(spaceId: String, body: JsonObject): MalaRequest

    /** The space's requests with [status], newest first: one page of 100, as a space has few open at a time. */
    suspend fun requests(spaceId: String, status: String): List<MalaRequest>
}

private val FRESH = RequestFlags(noCache = true)

class ApiMalaRemote(private val v1: MalaV1Api, private val v2: MalaV2Api) : MalaRemote {
    override suspend fun presetsJson(language: String?, search: String?, includeRecitations: Boolean, allTraditions: Boolean): JsonObject {
        val query = search?.trim()?.ifEmpty { null }
        val flags = RequestFlags(noCache = true, anonymous = allTraditions)
        val rows = mutableListOf<JsonObject>()
        var total = 0
        var lastUsedId: String? = null
        var skip = 0
        while (true) {
            val page = v2.accumulations("platform", skip, PAGE_SIZE, language, query, includeRecitations.takeIf { it }, flags)
            val pageRows = page.objects("accumulators")
            if (skip == 0) lastUsedId = page.string("last_used_id")
            rows += pageRows
            total = page.int("total") ?: rows.size
            skip += PAGE_SIZE
            if (pageRows.size < PAGE_SIZE || rows.size >= total) break
        }
        return JsonObject(
            mapOf(
                "accumulators" to JsonArray(rows),
                "total" to JsonPrimitive(total),
                "last_used_id" to (lastUsedId?.let(::JsonPrimitive) ?: JsonNull),
            ),
        )
    }

    override suspend fun accumulatorGroupsJson(accumulatorId: String, joinedOnly: Boolean, language: String?) =
        v1.accumulatorGroups(accumulatorId, joinedOnly, language, FRESH)

    override suspend fun accumulatorDetail(parentId: String): JsonObject? = try {
        v1.accumulatorDetail(parentId, FRESH)
    } catch (_: NotFoundException) {
        null
    }

    override suspend fun createUserAccumulator(parentId: String) =
        MalaCount.fromAccumulator(v1.createUserAccumulator(buildJsonObject { put("parent_id", parentId) }))

    override suspend fun updateUserAccumulator(accumulatorId: String, currentCount: Int) =
        MalaCount.fromAccumulator(v1.updateUserAccumulator(accumulatorId, buildJsonObject { put("current_count", currentCount) }))

    override suspend fun deleteUserAccumulator(accumulatorId: String) = v1.deleteUserAccumulator(accumulatorId)

    override suspend fun submitGroupCount(groupAccumulatorId: String, currentCount: Int) =
        v1.submitGroupCount(groupAccumulatorId, buildJsonObject { put("current_count", currentCount) })

    override suspend fun deleteGroupAccumulator(groupAccumulatorId: String) = v1.deleteGroupAccumulator(groupAccumulatorId)

    private companion object {
        const val PAGE_SIZE = 100
    }
}

class ApiMalaAppearanceRemote(private val v2: MalaV2Api) : MalaAppearanceRemote {
    override suspend fun deityImages(mantraId: String) = MalaImageOption.listOf(v2.deityImages(mantraId))

    override suspend fun skins(spaceId: String?) =
        MalaSkin.listOf(if (spaceId == null) v2.malaSkins(null, null) else v2.malaSkins("space", spaceId))

    override suspend fun appearance(mantraId: String) = MantraAppearance.fromJson(mantraId, v2.appearance(mantraId))

    override suspend fun updateAppearance(mantraId: String, deityImage: AppearancePick?, malaSkin: AppearancePick?): MantraAppearance {
        val body = buildJsonObject {
            deityImage?.let { put("deity_image_id", it.id) }
            malaSkin?.let { put("mala_skin_id", it.id) }
        }
        return MantraAppearance.fromJson(mantraId, v2.updateAppearance(mantraId, body))
    }
}

class ApiSpaceMantraRemote(private val v2: MalaV2Api) : SpaceMantraRemote {
    override suspend fun spaceMantras(spaceId: String) = SpaceMantra.listOf(v2.mantras("space", spaceId))

    override suspend fun platformMantraIds() = SpaceMantra.listOf(v2.mantras(null, null)).mapNotNullTo(LinkedHashSet()) { it.id.ifEmpty { null } }

    override suspend fun uploadRequestImage(spaceId: String, bytes: ByteArray, fileName: String, mimeType: String): String {
        val part = MultipartBody.Part.createFormData("file", fileName, bytes.toRequestBody(mimeType.toMediaTypeOrNull()))
        return v2.uploadRequestImage(spaceId, part).string("key")?.ifEmpty { null }
            ?: throw ServerException("Mala request image upload returned no key")
    }

    override suspend fun createRequest(spaceId: String, body: JsonObject): MalaRequest {
        val request = MalaRequest.fromJson(v2.createRequest(spaceId, body, RequestFlags(noRetry = true)))
        if (request.id.isEmpty()) throw ServerException("Mala request returned no id")
        return request
    }

    override suspend fun requests(spaceId: String, status: String) = MalaRequest.listOf(v2.requests(spaceId, status, 0, 100))
}
