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

    private companion object {
        val EMPTY = JsonObject(emptyMap())
    }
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
