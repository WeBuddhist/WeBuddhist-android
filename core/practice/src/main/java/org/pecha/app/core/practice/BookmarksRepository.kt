package org.pecha.app.core.practice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome

/**
 * The user's bookmarks: one combined list (the screen filters it per tab),
 * stored copy first; and checking, saving and removing one. Ported from
 * Flutter `BookmarkRepository` (WeBuddhist-app d3a07e671). Signed out, there
 * is no list and nothing is requested.
 */
class BookmarksRepository(
    private val remote: BookmarksRemote,
    private val store: ScreenCacheStore,
    private val currentUserId: () -> String?,
) {
    /** Every row as served, stored per user and content language (`all` when none). Unreadable rows are dropped. */
    fun bookmarks(language: String?): CachedResource<List<Bookmark>>? {
        val userId = currentUserId()?.ifEmpty { null } ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("bookmarks", userId, language ?: "all"),
            fetchJson = { remote.bookmarks(language) },
            fromJson = ::parseBookmarks,
            failureMessage = "Failed to load bookmarks",
        )
    }

    fun watchBookmarks(language: String?): Flow<Outcome<List<Bookmark>>> =
        bookmarks(language)?.watch() ?: flowOf(Outcome.Error(NOT_SIGNED_IN))

    suspend fun refreshBookmarks(language: String?): Outcome<List<Bookmark>> =
        bookmarks(language)?.refresh() ?: Outcome.Error(NOT_SIGNED_IN)

    /** From the network, not stored. */
    suspend fun fetchBookmarks(language: String?): Outcome<List<Bookmark>> =
        outcome("Failed to load bookmarks") { parseBookmarks(remote.bookmarks(language)) }

    /** Already bookmarked counts as saved. */
    suspend fun createBookmark(type: BookmarkType, sourceId: String, name: String? = null): Outcome<Unit> =
        outcome("Failed to create bookmark") { remote.create(type, sourceId, name) }

    /** Pass [type] when known, so the check is unambiguous. */
    suspend fun checkBookmarkExists(sourceId: String, type: BookmarkType? = null): Outcome<BookmarkExistsResult> =
        outcome("Failed to check bookmark status") { remote.exists(sourceId, type) }

    suspend fun deleteBookmark(bookmarkId: String): Outcome<Unit> =
        outcome("Failed to remove bookmark") { remote.delete(bookmarkId) }

    private companion object {
        val NOT_SIGNED_IN = AuthenticationFailure("Not authenticated")

        fun parseBookmarks(json: JsonElement): List<Bookmark> =
            json.jsonArray.filterIsInstance<JsonObject>().mapNotNull(Bookmark::fromJson)
    }
}
