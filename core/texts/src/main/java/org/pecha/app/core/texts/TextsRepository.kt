package org.pecha.app.core.texts

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.Outcome

/**
 * The reader's pages, saved in the screen cache so a text opens at once and
 * offline, plus in-text search, verse alignment and the outline. Ported
 * from Flutter `texts/data/repositories/texts_repository.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */
class TextsRepository(
    private val remote: TextRemote,
    private val store: ScreenCacheStore,
    /** Where a stored page's background refresh runs: it finishes even when the reader has closed. */
    private val scope: CoroutineScope,
) {
    /**
     * The stored page at once, refreshed in the background; otherwise the
     * network. [forceRefresh] waits for the server's page (pull-to-refresh).
     */
    suspend fun fetchTextDetails(params: TextDetailsParams, forceRefresh: Boolean = false): Outcome<ReaderResponse> {
        val page = pageResource(params)
        if (!forceRefresh) {
            val stored = page.read()
            if (stored != null) {
                scope.launch { page.refresh() }
                return Outcome.Success(stored)
            }
        }
        return page.refresh()
    }

    suspend fun multilingualSearch(query: String, language: String? = null, textId: String? = null): Outcome<MultilingualSearchResponse> = try {
        Outcome.Success(remote.multilingualSearch(query, language, textId))
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Outcome.Error(ExceptionMapper.map(e, "Failed to perform multilingual search"))
    }

    /** See [TextRemote.alignSegment]. A failed lookup counts as no counterpart, so callers treat it like a missing verse. */
    suspend fun alignSegment(segmentId: String, sourceTextId: String, targetTextId: String): String? = try {
        remote.alignSegment(segmentId, sourceTextId, targetTextId)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Aligning segment $segmentId failed: $e")
        null
    }

    /** See [TextRemote.fetchOutline]. A failed fetch counts as no table of contents: the reader falls back to the headings it has loaded. */
    suspend fun fetchOutline(textId: String, versionId: String? = null): TextOutline = try {
        remote.fetchOutline(textId, versionId)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Table of contents for $textId failed: $e")
        TextOutline.EMPTY
    }

    private fun pageResource(params: TextDetailsParams): CachedResource<ReaderResponse> {
        val key = pageKey(params)
        return CachedResource(
            store = store,
            key = key,
            fetchJson = {
                val fresh = remote.fetchTextDetails(params)
                // A page without its marks never replaces a stored one that has them.
                val saved = if (fresh.isPartial) savedPage(key) else null
                (saved?.takeUnless { it.isPartial } ?: fresh).toJson()
            },
            fromJson = { ReaderResponse.fromJson(it.jsonObject) },
            failureMessage = "Failed to load text content",
        )
    }

    private suspend fun savedPage(key: String): ReaderResponse? {
        val raw = store.read(key) ?: return null
        return try {
            ReaderResponse.fromJson(Json.parseToJsonElement(raw).jsonObject)
        } catch (e: Exception) {
            Log.w(TAG, "Stored page $key is unreadable: $e")
            null
        }
    }

    companion object {
        private const val TAG = "TextsRepository"

        /** Flutter's key (`text_details`, version 8), so the group's eviction limit applies. */
        fun pageKey(params: TextDetailsParams): String = ScreenCacheKey.public(
            "text_details",
            language = params.language ?: "default",
            version = 8,
            params = listOf(
                params.textId,
                params.contentId.orEmpty(),
                params.versionId.orEmpty(),
                params.segmentId.orEmpty(),
                params.direction.orEmpty(),
                params.size?.toString().orEmpty(),
            ),
        )
    }
}
