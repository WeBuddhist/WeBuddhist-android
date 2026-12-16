package org.pecha.app.core.practice

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.json.objects
import org.pecha.app.core.network.RequestFlags

/*
 * What the routine and bookmark repositories need from the backend, as
 * Flutter's datasources give it: reads return the JSON as served (so the
 * screen cache stores exactly that), and failures throw the `AppException`
 * the error interceptor made. Fakes implement these in tests.
 */

interface RoutineRemote {
    /** The routine as served, or null when the user has none yet. */
    suspend fun userRoutine(language: String, skip: Int = 0, limit: Int = 20): JsonObject?

    /** `RoutineWithTimeBlocksResponse`. A 409 (`ValidationException`, status 409) means a routine exists already. */
    suspend fun createRoutine(block: TimeBlockRequest): JsonObject

    /** `TimeBlockDTO`. A 409 means a block at that time exists already. */
    suspend fun createTimeBlock(routineId: String, block: TimeBlockRequest): JsonObject

    /** `TimeBlockDTO`. Replaces every session of the block. */
    suspend fun updateTimeBlock(routineId: String, timeBlockId: String, block: TimeBlockRequest): JsonObject

    suspend fun deleteTimeBlock(routineId: String, timeBlockId: String)

    /** `RoutineInfoResponse`, or null when the user has no routine yet (zero counts). */
    suspend fun routineInfo(): JsonObject?
}

interface BookmarksRemote {
    /** Every bookmark row as served, all pages, titles in [language]. */
    suspend fun bookmarks(language: String?): JsonArray

    /** Already bookmarked (409) counts as saved. */
    suspend fun create(type: BookmarkType, sourceId: String, name: String? = null)

    suspend fun exists(sourceId: String, type: BookmarkType? = null): BookmarkExistsResult

    suspend fun delete(bookmarkId: String)
}

private val FRESH = RequestFlags(noCache = true)

class ApiRoutineRemote(private val v1: PracticeV1Api) : RoutineRemote {
    override suspend fun userRoutine(language: String, skip: Int, limit: Int): JsonObject? = try {
        v1.userRoutine(language, skip, limit, FRESH)
    } catch (_: NotFoundException) {
        null
    } catch (e: ValidationException) {
        // The backend answers 400 "No routine…" before the first block is made.
        if (e.statusCode == 400 && e.message.contains("no routine", ignoreCase = true)) null else throw e
    }

    override suspend fun createRoutine(block: TimeBlockRequest) = v1.createRoutine(block.toJson())

    override suspend fun createTimeBlock(routineId: String, block: TimeBlockRequest) = v1.createTimeBlock(routineId, block.toJson())

    override suspend fun updateTimeBlock(routineId: String, timeBlockId: String, block: TimeBlockRequest) =
        v1.updateTimeBlock(routineId, timeBlockId, block.toJson())

    override suspend fun deleteTimeBlock(routineId: String, timeBlockId: String) = v1.deleteTimeBlock(routineId, timeBlockId)

    override suspend fun routineInfo(): JsonObject? = try {
        v1.routineInfo(FRESH)
    } catch (e: ValidationException) {
        // The same 400 "No routine…" as the routine itself (Flutter `RoutineInfoRemoteDatasource`).
        if (e.statusCode == 400 && e.message.contains("no routine", ignoreCase = true)) null else throw e
    }
}

class ApiBookmarksRemote(private val v1: PracticeV1Api) : BookmarksRemote {
    /** Pages of [PAGE_SIZE] until a short or empty page, or the reported total. */
    override suspend fun bookmarks(language: String?): JsonArray {
        val rows = mutableListOf<JsonObject>()
        var parsed = 0
        var skip = 0
        while (true) {
            val page = v1.bookmarks(skip, PAGE_SIZE, language?.ifEmpty { null }, FRESH)
            val pageRows = page.objects("bookmarks")
            rows += pageRows
            val read = BookmarksPage.fromJson(page)
            parsed += read.bookmarks.size
            skip += PAGE_SIZE
            if (read.bookmarks.isEmpty() || read.bookmarks.size < PAGE_SIZE || parsed >= read.total) break
        }
        return JsonArray(rows)
    }

    override suspend fun create(type: BookmarkType, sourceId: String, name: String?) {
        try {
            v1.createBookmark(
                buildJsonObject {
                    put("type", type.wire)
                    put("source_id", sourceId)
                    name?.ifEmpty { null }?.let { put("name", it) }
                },
            )
        } catch (e: ValidationException) {
            if (e.statusCode != 409) throw e
        }
    }

    override suspend fun exists(sourceId: String, type: BookmarkType?) =
        BookmarkExistsResult.fromJson(v1.bookmarkExists(sourceId, type?.wire, FRESH))

    override suspend fun delete(bookmarkId: String) = v1.deleteBookmark(bookmarkId)

    companion object {
        const val PAGE_SIZE = 50
    }
}
