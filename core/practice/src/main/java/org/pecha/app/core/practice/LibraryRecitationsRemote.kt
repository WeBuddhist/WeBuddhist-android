package org.pecha.app.core.practice

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.pecha.app.core.library.LibraryLicense
import org.pecha.app.core.library.LibraryRepository
import org.pecha.app.core.library.LibraryText

/**
 * Chant catalogue and search from the library API; the user's chant books
 * still come from the main API. Ported from Flutter
 * `library/data/adapters/library_recitations_remote_datasource.dart`
 * (WeBuddhist-app 19a2d0e2a).
 *
 * [traditionTagIds] narrows the catalogue to the user's traditions: the
 * library is asked for `tag_id=chants&tag_id=t1,t2`, i.e. chants AND any of
 * the traditions, so all filtering happens server-side. It is read on every
 * call, where Flutter rebuilt the datasource when the traditions changed.
 */
class LibraryRecitationsRemote(
    private val library: LibraryRepository,
    private val collections: ChantBooksRemote,
    /** Null when the build has no chants tag configured. */
    private val tagId: String?,
    private val traditionTagIds: () -> List<String> = { emptyList() },
) : RecitationsRemote {
    private fun traditions(): List<String> = traditionTagIds().distinct()

    /**
     * The license param sets these apart from lists stored before the license
     * filter, which can hold copyrighted chants (Flutter issue #1128).
     * `chants-and-` sets them apart from lists that hold other traditions'
     * chants (issue #1118).
     */
    override val cacheKeyParams: List<String>
        get() {
            val traditions = traditions()
            return listOfNotNull(LibraryLicense.cacheKeyParam, traditions.takeIf { it.isNotEmpty() }?.let { "chants-and-${it.joinToString("-")}" })
        }

    /**
     * `search` becomes the library title filter; `total` is made up from
     * `has_more` so [RecitationsPage.hasMore] keeps working, and `nextSkip` is
     * the raw library offset. Each chant's `textId` is its edition id, the id
     * the rest of the app stores.
     */
    override suspend fun fetchRecitationsPage(query: RecitationsQuery): RecitationsPage = coroutineScope {
        val skip = query.skip ?: 0
        val limit = (query.limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val search = query.search?.trim()
        // Chant books come from another API: when they fail the chants still list.
        val books = if (query.includeCollections) {
            async {
                try {
                    loadAllCollections()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Recitation collections failed: $e")
                    emptyList()
                }
            }
        } else {
            null
        }

        var texts = emptyList<LibraryText>()
        var hasMore = false
        var nextSkip = skip
        val tooShort = !search.isNullOrEmpty() && search.length < MIN_TITLE_QUERY_LENGTH
        if (!tooShort) {
            val chantsTag = checkNotNull(tagId) { "LIBRARY_CHANTS_TAG_ID is not configured" }
            val traditions = traditions()
            val page = library.fetchChants(
                // (chants) AND (any tradition).
                tagGroups = listOfNotNull(chantsTag, traditions.takeIf { it.isNotEmpty() }?.joinToString(",")),
                language = query.language,
                title = search,
                limit = limit,
                offset = skip,
                noCache = query.noCache,
            )
            // Every library text counts towards the next offset, edition-less ones included, so pages never repeat.
            nextSkip = skip + page.items.size
            hasMore = page.hasMore && page.items.isNotEmpty()
            // A text without an edition has nothing to open, so it is not listed.
            texts = page.items.filter { it.primaryEditionId != null }
        }

        // No first-verse preview: it cost two more calls per chant.
        RecitationsPage(
            recitations = texts.map { Recitation(textId = it.primaryEditionId!!, title = it.displayTitle, language = it.language) },
            collections = books?.await().orEmpty(),
            skip = skip,
            limit = limit,
            total = nextSkip + if (hasMore) 1 else 0,
            nextSkip = nextSkip,
        )
    }

    /** Pages by the offset it asked for, not the one echoed back, and stops on a page with nothing new so a server ignoring `skip` cannot loop it. */
    private suspend fun loadAllCollections(): List<RecitationListCollection> {
        val rows = mutableListOf<RecitationListCollection>()
        val seen = HashSet<String>()
        var skip = 0
        repeat(MAX_COLLECTION_PAGES) {
            val page = collections.list(skip = skip, limit = COLLECTIONS_PAGE_SIZE)
            val fresh = page.collections.filter { seen.add(it.id) }
            rows += fresh.map { RecitationListCollection(collectionId = it.id, name = it.name, imageUrl = it.imgUrl, itemCount = it.itemCount) }
            skip += page.collections.size
            if (fresh.isEmpty() || skip >= page.total) return rows
        }
        Log.w(TAG, "Stopped listing collections after $MAX_COLLECTION_PAGES pages")
        return rows
    }

    private companion object {
        const val TAG = "LibraryRecitations"
        const val DEFAULT_LIMIT = 20
        const val MAX_LIMIT = 100
        const val MIN_TITLE_QUERY_LENGTH = 2
        const val COLLECTIONS_PAGE_SIZE = 20
        const val MAX_COLLECTION_PAGES = 50
    }
}
