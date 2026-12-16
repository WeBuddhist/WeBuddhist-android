package org.pecha.app.core.practice

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.pecha.app.core.error.ValidationException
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

/**
 * Chant books on v2 `/chant-collections` (`@ApiV2`), the user's own and,
 * for its admins, a space's. v2 forwards each call to the v1 handler of
 * the book's owner, so bodies and ids are v1's. `X-Timezone`, which
 * decides "today" for completions, comes from the timezone interceptor.
 */
interface ChantBooksApi {
    @Multipart
    @POST("chant-collections/images")
    suspend fun uploadImage(@Part file: MultipartBody.Part): JsonObject

    @POST("chant-collections")
    suspend fun create(@Body body: JsonObject, @Tag flags: RequestFlags): JsonObject

    @GET("chant-collections")
    suspend fun list(
        @Query("owner_type") ownerType: String,
        @Query("owner_id") ownerId: String,
        @Query("view") view: String?,
        @Query("skip") skip: Int,
        @Query("limit") limit: Int,
        @Query("include") include: String?,
        @Query("search") search: String?,
    ): JsonObject

    @GET("chant-collections/{id}")
    suspend fun detail(@Path("id") id: String, @Query("view") view: String?, @Tag flags: RequestFlags): JsonObject

    @PATCH("chant-collections/{id}")
    suspend fun update(@Path("id") id: String, @Body body: JsonObject): JsonObject

    @DELETE("chant-collections/{id}")
    suspend fun delete(@Path("id") id: String)

    @POST("chant-collections/{id}/items")
    suspend fun addItems(@Path("id") id: String, @Body body: JsonObject): JsonObject

    @PUT("chant-collections/{id}/items/order")
    suspend fun reorderItems(@Path("id") id: String, @Body body: JsonObject): JsonObject

    @PATCH("chant-collections/{id}/items/{itemId}")
    suspend fun updateItem(@Path("id") id: String, @Path("itemId") itemId: String, @Body body: JsonObject): JsonObject

    @DELETE("chant-collections/{id}/items/{itemId}")
    suspend fun deleteItem(@Path("id") id: String, @Path("itemId") itemId: String)

    @PUT("chant-collections/{id}/items/{itemId}/audio")
    suspend fun setItemAudio(@Path("id") id: String, @Path("itemId") itemId: String, @Body body: JsonObject): JsonObject

    @GET("chant-collections/{id}/completions")
    suspend fun todayCompletions(@Path("id") id: String, @Tag flags: RequestFlags): JsonObject

    @POST("chant-collections/{id}/completions")
    suspend fun complete(@Path("id") id: String, @Body body: JsonObject)

    @GET("chant-collections/{id}/completions/days")
    suspend fun completionDays(@Path("id") id: String, @Tag flags: RequestFlags): JsonObject
}

/**
 * What the chant book repository needs, as Flutter's
 * `MyRecitationCollectionsRemoteDatasource` gives it. Detail and day count
 * come back as served, so the screen cache stores exactly that.
 */
interface ChantBooksRemote {
    /** A cover image; pass the answer's `key` as `img_url`. */
    suspend fun uploadImage(bytes: ByteArray, fileName: String, mimeType: String): CollectionImageUpload

    /** A space book starts as a draft. [imgUrl] is an upload `key`, or `""` for no cover (the API requires the field). */
    suspend fun create(name: String, imgUrl: String, owner: ChantBookOwner = ChantBookOwner.Me): MyRecitationCollection

    /** [limit] capped at [MAX_PAGE_SIZE]; [search] matches the name; a space's list is its admins' view, drafts included. */
    suspend fun list(
        skip: Int = 0,
        limit: Int = 20,
        scope: RecitationCollectionScope? = null,
        search: String? = null,
        owner: ChantBookOwner = ChantBookOwner.Me,
    ): MyRecitationCollectionsPage

    /** [manage]: a space admin's view, with drafts and status; without it a draft is a 404. */
    suspend fun detailJson(id: String, manage: Boolean = false): JsonObject

    suspend fun update(id: String, request: UpdateCollectionRequest): MyRecitationCollection

    suspend fun delete(id: String)

    /** One request in [textIds]' order, ids trimmed, blanks and repeats dropped; none left sends nothing. */
    suspend fun addItems(id: String, textIds: List<String>): AddedCollectionItems

    /** Space books only (a personal book answers 501). Returns the admin detail. */
    suspend fun reorderItems(id: String, itemIds: List<String>): MyRecitationCollectionDetail

    /** Personal books only (a space book answers 501). The value must be unique in the book. */
    suspend fun updateItemDisplayOrder(id: String, itemId: String, displayOrder: Double): MyRecitationCollectionItem

    /** [itemId] is the collection item's id, not the text's. */
    suspend fun deleteItem(id: String, itemId: String)

    /** The whole list, in order; the first is the default voice, `[]` clears. Returns the detail. */
    suspend fun setItemAudio(id: String, itemId: String, assetIds: List<String>): MyRecitationCollectionDetail

    suspend fun todayCompletions(id: String): Set<String>

    /** Already completed today (409) counts as done. */
    suspend fun complete(id: String, chantId: String)

    suspend fun completionDaysJson(id: String): JsonObject

    companion object {
        /** The most books the list returns at once. */
        const val MAX_PAGE_SIZE = 50
    }
}

private val FRESH = RequestFlags(noCache = true)

class ApiChantBooksRemote(private val api: ChantBooksApi) : ChantBooksRemote {
    override suspend fun uploadImage(bytes: ByteArray, fileName: String, mimeType: String): CollectionImageUpload {
        val part = MultipartBody.Part.createFormData("file", fileName, bytes.toRequestBody(mimeType.toMediaTypeOrNull()))
        return CollectionImageUpload.fromJson(api.uploadImage(part))
    }

    override suspend fun create(name: String, imgUrl: String, owner: ChantBookOwner): MyRecitationCollection {
        val body = buildJsonObject {
            put("owner_type", owner.ownerType)
            if (owner is ChantBookOwner.Space) put("owner_id", owner.spaceId)
            put("name", name)
            put("img_url", imgUrl)
        }
        // A replay after the server saved it would make a second book.
        return MyRecitationCollection.fromJson(api.create(body, RequestFlags(noRetry = true)))
    }

    override suspend fun list(
        skip: Int,
        limit: Int,
        scope: RecitationCollectionScope?,
        search: String?,
        owner: ChantBookOwner,
    ) = MyRecitationCollectionsPage.fromJson(
        api.list(
            ownerType = owner.ownerType,
            ownerId = owner.ownerId,
            view = if (owner is ChantBookOwner.Space) "manage" else null,
            skip = skip,
            limit = limit.coerceIn(1, ChantBooksRemote.MAX_PAGE_SIZE),
            include = if (scope == RecitationCollectionScope.WITH_IMPORTS) "imports" else null,
            search = search?.trim()?.ifEmpty { null },
        ),
    )

    override suspend fun detailJson(id: String, manage: Boolean) = api.detail(id, if (manage) "manage" else null, FRESH)

    override suspend fun update(id: String, request: UpdateCollectionRequest) = MyRecitationCollection.fromJson(api.update(id, request.toJson()))

    override suspend fun delete(id: String) = api.delete(id)

    override suspend fun addItems(id: String, textIds: List<String>): AddedCollectionItems {
        val unique = textIds.map(String::trim).filter(String::isNotEmpty).distinct()
        if (unique.isEmpty()) return AddedCollectionItems(collectionId = id, addedCount = 0)
        return AddedCollectionItems.fromJson(api.addItems(id, stringsBody("text_ids", unique)))
    }

    override suspend fun reorderItems(id: String, itemIds: List<String>) =
        MyRecitationCollectionDetail.fromJson(api.reorderItems(id, stringsBody("item_ids", itemIds)))

    override suspend fun updateItemDisplayOrder(id: String, itemId: String, displayOrder: Double) =
        MyRecitationCollectionItem.fromJson(api.updateItem(id, itemId, buildJsonObject { put("display_order", displayOrder) }))

    override suspend fun deleteItem(id: String, itemId: String) = api.deleteItem(id, itemId)

    override suspend fun setItemAudio(id: String, itemId: String, assetIds: List<String>) =
        MyRecitationCollectionDetail.fromJson(api.setItemAudio(id, itemId, stringsBody("asset_ids", assetIds)))

    override suspend fun todayCompletions(id: String) = completedChantIdsOf(api.todayCompletions(id, FRESH))

    override suspend fun complete(id: String, chantId: String) {
        try {
            api.complete(id, buildJsonObject { put("chant_id", chantId) })
        } catch (e: ValidationException) {
            if (e.statusCode != 409) throw e
        }
    }

    override suspend fun completionDaysJson(id: String) = api.completionDays(id, FRESH)
}
