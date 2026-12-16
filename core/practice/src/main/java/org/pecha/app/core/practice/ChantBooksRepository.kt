package org.pecha.app.core.practice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.PartialCollectionCreateFailure
import org.pecha.app.core.error.ServerFailure
import org.pecha.app.core.error.getOrNull
import org.pecha.app.core.error.outcome

/**
 * Chant books: a book's detail and its completion day count stored first,
 * everything else from the network. Ported from Flutter
 * `MyRecitationCollectionsRepository` (WeBuddhist-app d3a07e671).
 */
class ChantBooksRepository(
    private val remote: ChantBooksRemote,
    private val store: ScreenCacheStore,
    private val currentUserId: () -> String?,
) {
    /** [manage] (a space admin's view) is stored apart, so a member never sees a draft and an admin never a stale public copy. */
    fun collectionDetail(id: String, manage: Boolean = false) = CachedResource(
        store = store,
        key = ScreenCacheKey.user("recitation_collection", currentUserId(), "all", params = listOfNotNull(id, "manage".takeIf { manage })),
        fetchJson = { remote.detailJson(id, manage) },
        fromJson = { MyRecitationCollectionDetail.fromJson(it.jsonObject) },
        failureMessage = "Failed to load collection",
    )

    fun completionDaysCount(id: String) = CachedResource(
        store = store,
        key = ScreenCacheKey.user("recitation_collection_days", currentUserId(), "all", params = listOf(id)),
        fetchJson = { remote.completionDaysJson(id) },
        fromJson = { completionDayCountOf(it.jsonObject) },
        failureMessage = "Failed to load completion day count",
    )

    fun watchCollectionDetail(id: String, manage: Boolean = false): Flow<Outcome<MyRecitationCollectionDetail>> = collectionDetail(id, manage).watch()

    suspend fun refreshCollectionDetail(id: String, manage: Boolean = false) = collectionDetail(id, manage).refresh()

    fun watchCompletionDaysCount(id: String): Flow<Outcome<Int>> = completionDaysCount(id).watch()

    /** Always fetches: use after a completion. */
    suspend fun refreshCompletionDaysCount(id: String) = completionDaysCount(id).refresh()

    suspend fun uploadImage(bytes: ByteArray, fileName: String, mimeType: String) =
        outcome("Failed to upload collection image") { remote.uploadImage(bytes, fileName, mimeType) }

    suspend fun createCollection(name: String, imgUrl: String, owner: ChantBookOwner = ChantBookOwner.Me) =
        outcome("Failed to create collection") { remote.create(name, imgUrl, owner) }

    /** The user's own books without imports: the ones a chant can be added to. */
    suspend fun getOwnCollections(pageSize: Int = 50, maxPages: Int = 20) =
        outcome("Failed to load chant books") { allPages(pageSize, maxPages, RecitationCollectionScope.OWN, ChantBookOwner.Me) }

    /** A space's books in its admins' view, drafts included, newest first. */
    suspend fun getSpaceCollections(spaceId: String, pageSize: Int = 50, maxPages: Int = 20) =
        outcome("Failed to load space chant books") { allPages(pageSize, maxPages, null, ChantBookOwner.Space(spaceId)) }

    /** Stops after [maxPages] so a server that misreports `total` cannot loop. */
    private suspend fun allPages(pageSize: Int, maxPages: Int, scope: RecitationCollectionScope?, owner: ChantBookOwner): List<MyRecitationCollection> {
        val books = mutableListOf<MyRecitationCollection>()
        repeat(maxPages) {
            val page = remote.list(skip = books.size, limit = pageSize, scope = scope, owner = owner)
            books += page.collections
            if (page.collections.isEmpty() || books.size >= page.total) return books
        }
        return books
    }

    /** From the network, not stored. */
    suspend fun getCollectionDetail(id: String, manage: Boolean = false) =
        outcome("Failed to load collection") { MyRecitationCollectionDetail.fromJson(remote.detailJson(id, manage)) }

    suspend fun deleteCollection(id: String) = outcome("Failed to delete collection") { remote.delete(id) }

    /** A null [imgUrl] keeps the cover. */
    suspend fun updateCollection(id: String, name: String, imgUrl: String? = null) =
        outcome("Failed to update collection") { remote.update(id, UpdateCollectionRequest(name = name, imgUrl = imgUrl)) }

    /** For a space book only its admins may; others get a 403. */
    suspend fun updateCollectionStatus(id: String, status: ChantBookStatus) =
        outcome("Failed to change who can see it") { remote.update(id, UpdateCollectionRequest(status = status)) }

    suspend fun reorderCollectionItems(id: String, itemIds: List<String>) =
        outcome("Failed to reorder chants") { remote.reorderItems(id, itemIds) }

    suspend fun setCollectionItemAudio(id: String, itemId: String, assetIds: List<String>) =
        outcome("Failed to save the chant's audio") { remote.setItemAudio(id, itemId, assetIds) }

    /**
     * A fresh link to recording [assetId]: the links in a book expire. Reads
     * the public view, or the admins' when that hides the book (a draft).
     * Throws when the book cannot be read or no longer offers it.
     */
    suspend fun freshAudioUrl(collectionId: String, assetId: String): String {
        val json = try {
            remote.detailJson(collectionId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            remote.detailJson(collectionId, manage = true)
        }
        return MyRecitationCollectionDetail.fromJson(json).items.flatMap { it.audio }.firstOrNull { it.id == assetId }?.url
            ?: throw IllegalStateException("Recording $assetId is no longer in $collectionId")
    }

    suspend fun deleteCollectionItem(id: String, itemId: String) =
        outcome("Failed to remove chant from collection") { remote.deleteItem(id, itemId) }

    suspend fun updateCollectionItemDisplayOrder(id: String, itemId: String, displayOrder: Double) =
        outcome("Failed to reorder chant in collection") { remote.updateItemDisplayOrder(id, itemId, displayOrder) }

    suspend fun addItemsToCollection(id: String, textIds: List<String>) =
        outcome("Failed to add chants to collection") { remote.addItems(id, textIds) }

    suspend fun getTodayCompletions(id: String) = outcome("Failed to load completed recitations") { remote.todayCompletions(id) }

    suspend fun completeChant(id: String, chantId: String) = outcome("Failed to complete recitation") { remote.complete(id, chantId) }

    suspend fun getCompletionDaysCount(id: String) =
        outcome("Failed to load completion day count") { completionDayCountOf(remote.completionDaysJson(id)) }

    /**
     * Creates a book (unless [existingCollectionId] is given), then adds
     * [textIds]. When the book was saved but adding failed, returns
     * [PartialCollectionCreateFailure] with its id, so a retry adds the
     * chants without making a second book. A retry does not write [name] or
     * [imgUrl]: callers lock those once they hold an id. The book is read
     * back so only missing chants are added; a space book in its admin view,
     * since a new one is a draft.
     */
    suspend fun createCollectionWithItems(
        name: String,
        imgUrl: String,
        textIds: List<String>,
        existingCollectionId: String? = null,
        owner: ChantBookOwner = ChantBookOwner.Me,
    ): Outcome<MyRecitationCollection> {
        val spaceId = (owner as? ChantBookOwner.Space)?.spaceId
        val existingId = existingCollectionId?.trim()?.ifEmpty { null }
        var idsToAdd = textIds
        val collection: MyRecitationCollection
        if (existingId != null) {
            val detail = getCollectionDetail(existingId, manage = spaceId != null).getOrNull()
            // Detail unavailable: keep the id, so the retry still targets the saved book.
            collection = detail?.let {
                MyRecitationCollection(
                    id = it.id.ifEmpty { existingId },
                    name = it.name,
                    imgUrl = it.imgUrl,
                    createdAt = it.createdAt,
                    updatedAt = it.updatedAt,
                    spaceId = it.spaceId ?: spaceId,
                    status = it.status,
                )
            } ?: MyRecitationCollection(id = existingId, name = name, imgUrl = imgUrl, spaceId = spaceId)
            if (detail != null) {
                val present = detail.items.mapTo(mutableSetOf()) { it.textId }
                idsToAdd = textIds.filterNot { it in present }
            }
        } else {
            when (val created = createCollection(name, imgUrl, owner)) {
                is Outcome.Error -> return created
                is Outcome.Success -> collection = created.value
            }
        }
        if (idsToAdd.isEmpty()) return Outcome.Success(collection)
        if (collection.id.isEmpty()) return Outcome.Error(ServerFailure("Failed to create collection: missing collection id"))
        return when (val added = addItemsToCollection(collection.id, idsToAdd)) {
            is Outcome.Success -> Outcome.Success(collection)
            is Outcome.Error -> Outcome.Error(
                PartialCollectionCreateFailure(
                    "Collection was created but chants could not be added: ${added.failure.message}",
                    collectionId = collection.id,
                ),
            )
        }
    }
}
