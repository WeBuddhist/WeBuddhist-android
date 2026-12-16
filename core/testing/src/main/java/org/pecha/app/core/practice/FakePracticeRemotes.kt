package org.pecha.app.core.practice

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/*
 * Remotes the test scripts: each call answers from its `on…` function and
 * is recorded in `calls` as `"name arg1 arg2"` before it answers. Throw
 * from a function to fail the call.
 */

class FakeRoutineRemote : RoutineRemote {
    val calls = mutableListOf<String>()

    /** Null: the user has no routine yet. */
    var onUserRoutine: (language: String) -> JsonObject? = { null }
    var onCreateRoutine: (TimeBlockRequest) -> JsonObject = { EMPTY }
    var onCreateTimeBlock: (routineId: String, TimeBlockRequest) -> JsonObject = { _, _ -> EMPTY }
    var onUpdateTimeBlock: (routineId: String, timeBlockId: String, TimeBlockRequest) -> JsonObject = { _, _, _ -> EMPTY }
    var onDeleteTimeBlock: (routineId: String, timeBlockId: String) -> Unit = { _, _ -> }

    /** Null: the user has no routine yet. */
    var onRoutineInfo: () -> JsonObject? = { null }

    private inline fun <T> call(vararg parts: Any?, answer: () -> T): T {
        calls += parts.joinToString(" ")
        return answer()
    }

    override suspend fun userRoutine(language: String, skip: Int, limit: Int) = call("userRoutine", language, skip, limit) { onUserRoutine(language) }

    override suspend fun createRoutine(block: TimeBlockRequest) = call("createRoutine", block.time) { onCreateRoutine(block) }

    override suspend fun createTimeBlock(routineId: String, block: TimeBlockRequest) =
        call("createTimeBlock", routineId, block.time) { onCreateTimeBlock(routineId, block) }

    override suspend fun updateTimeBlock(routineId: String, timeBlockId: String, block: TimeBlockRequest) =
        call("updateTimeBlock", routineId, timeBlockId, block.time) { onUpdateTimeBlock(routineId, timeBlockId, block) }

    override suspend fun deleteTimeBlock(routineId: String, timeBlockId: String) =
        call("deleteTimeBlock", routineId, timeBlockId) { onDeleteTimeBlock(routineId, timeBlockId) }

    override suspend fun routineInfo() = call("routineInfo") { onRoutineInfo() }
}

class FakeBookmarksRemote : BookmarksRemote {
    val calls = mutableListOf<String>()

    var onBookmarks: (language: String?) -> JsonArray = { JsonArray(emptyList()) }
    var onCreate: (BookmarkType, sourceId: String, name: String?) -> Unit = { _, _, _ -> }
    var onExists: (sourceId: String, BookmarkType?) -> BookmarkExistsResult = { _, _ -> BookmarkExistsResult(false) }
    var onDelete: (bookmarkId: String) -> Unit = {}

    private inline fun <T> call(vararg parts: Any?, answer: () -> T): T {
        calls += parts.joinToString(" ")
        return answer()
    }

    override suspend fun bookmarks(language: String?) = call("bookmarks", language) { onBookmarks(language) }

    override suspend fun create(type: BookmarkType, sourceId: String, name: String?) =
        call("create", type, sourceId, name) { onCreate(type, sourceId, name) }

    override suspend fun exists(sourceId: String, type: BookmarkType?) = call("exists", sourceId, type) { onExists(sourceId, type) }

    override suspend fun delete(bookmarkId: String) = call("delete", bookmarkId) { onDelete(bookmarkId) }
}

class FakeChantBooksRemote : ChantBooksRemote {
    val calls = mutableListOf<String>()

    var onUploadImage: (fileName: String) -> CollectionImageUpload = { CollectionImageUpload(key = "key") }
    var onCreate: (name: String, imgUrl: String, owner: ChantBookOwner) -> MyRecitationCollection = { name, _, owner ->
        MyRecitationCollection(id = "new", name = name, spaceId = (owner as? ChantBookOwner.Space)?.spaceId)
    }
    var onList: (skip: Int, limit: Int, scope: RecitationCollectionScope?, owner: ChantBookOwner) -> MyRecitationCollectionsPage =
        { _, _, _, _ -> MyRecitationCollectionsPage(emptyList()) }
    var onDetailJson: (id: String, manage: Boolean) -> JsonObject = { _, _ -> EMPTY }
    var onUpdate: (id: String, UpdateCollectionRequest) -> MyRecitationCollection = { id, r -> MyRecitationCollection(id = id, name = r.name.orEmpty()) }
    var onDelete: (id: String) -> Unit = {}
    var onAddItems: (id: String, textIds: List<String>) -> AddedCollectionItems = { id, ids -> AddedCollectionItems(id, ids.size) }
    var onReorderItems: (id: String, itemIds: List<String>) -> MyRecitationCollectionDetail = { id, _ -> MyRecitationCollectionDetail(id, "") }
    var onUpdateItemDisplayOrder: (id: String, itemId: String, Double) -> MyRecitationCollectionItem =
        { _, itemId, order -> MyRecitationCollectionItem(itemId, "", displayOrder = order) }
    var onDeleteItem: (id: String, itemId: String) -> Unit = { _, _ -> }
    var onSetItemAudio: (id: String, itemId: String, List<String>) -> MyRecitationCollectionDetail = { id, _, _ -> MyRecitationCollectionDetail(id, "") }
    var onTodayCompletions: (id: String) -> Set<String> = { emptySet() }
    var onComplete: (id: String, chantId: String) -> Unit = { _, _ -> }
    var onCompletionDaysJson: (id: String) -> JsonObject = { EMPTY }

    private inline fun <T> call(vararg parts: Any?, answer: () -> T): T {
        calls += parts.joinToString(" ")
        return answer()
    }

    override suspend fun uploadImage(bytes: ByteArray, fileName: String, mimeType: String) = call("uploadImage", fileName) { onUploadImage(fileName) }

    override suspend fun create(name: String, imgUrl: String, owner: ChantBookOwner) = call("create", name, owner.ownerId) { onCreate(name, imgUrl, owner) }

    override suspend fun list(skip: Int, limit: Int, scope: RecitationCollectionScope?, search: String?, owner: ChantBookOwner) =
        call("list", skip, limit, scope, owner.ownerId) { onList(skip, limit, scope, owner) }

    override suspend fun detailJson(id: String, manage: Boolean) = call("detail", id, manage) { onDetailJson(id, manage) }

    override suspend fun update(id: String, request: UpdateCollectionRequest) = call("update", id) { onUpdate(id, request) }

    override suspend fun delete(id: String) = call("delete", id) { onDelete(id) }

    override suspend fun addItems(id: String, textIds: List<String>) = call("addItems", id, textIds.joinToString(",")) { onAddItems(id, textIds) }

    override suspend fun reorderItems(id: String, itemIds: List<String>) = call("reorderItems", id) { onReorderItems(id, itemIds) }

    override suspend fun updateItemDisplayOrder(id: String, itemId: String, displayOrder: Double) =
        call("updateItemDisplayOrder", id, itemId, displayOrder) { onUpdateItemDisplayOrder(id, itemId, displayOrder) }

    override suspend fun deleteItem(id: String, itemId: String) = call("deleteItem", id, itemId) { onDeleteItem(id, itemId) }

    override suspend fun setItemAudio(id: String, itemId: String, assetIds: List<String>) = call("setItemAudio", id, itemId) { onSetItemAudio(id, itemId, assetIds) }

    override suspend fun todayCompletions(id: String) = call("todayCompletions", id) { onTodayCompletions(id) }

    override suspend fun complete(id: String, chantId: String) = call("complete", id, chantId) { onComplete(id, chantId) }

    override suspend fun completionDaysJson(id: String) = call("completionDays", id) { onCompletionDaysJson(id) }
}

class FakeRecitationsRemote : RecitationsRemote {
    val queries = mutableListOf<RecitationsQuery>()
    var onFetch: (RecitationsQuery) -> RecitationsPage = { RecitationsPage(emptyList()) }
    override var cacheKeyParams: List<String> = emptyList()

    override suspend fun fetchRecitationsPage(query: RecitationsQuery): RecitationsPage {
        queries += query
        return onFetch(query)
    }
}

private val EMPTY = JsonObject(emptyMap())
