package org.pecha.app.core.texts

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.pecha.app.core.library.LibraryReaderSegment
import org.pecha.app.core.library.LibraryRepository
import org.pecha.app.core.library.LibrarySearchResult
import org.pecha.app.core.library.LibraryText
import org.pecha.app.core.library.LibraryTocSection
import org.pecha.app.core.library.LibraryWindowDirection

/**
 * The reader's text pages, outline and in-text search. Throws; [TextsRepository]
 * catches. Flutter `TextRemoteDatasource`.
 */
interface TextRemote {
    /** With [TextDetailsParams.versionId] set (the parallel reader), that edition's page, paired with the text's verses. */
    suspend fun fetchTextDetails(params: TextDetailsParams): ReaderResponse

    /** [textId] is the edition to search within; hits are keyed by edition too. */
    suspend fun multilingualSearch(query: String, language: String? = null, textId: String? = null): MultilingualSearchResponse

    /**
     * This reader's id for [segmentId] of [sourceTextId]: the same verse in
     * [targetTextId], another edition or language of the same text. Null when
     * the texts are unrelated or the verse has no counterpart.
     */
    suspend fun alignSegment(segmentId: String, sourceTextId: String, targetTextId: String): String?

    /**
     * [textId]'s whole table of contents, placed on its verses. With
     * [versionId], that edition's instead, numbered like [textId]'s verses
     * the way the parallel reader pairs them. Empty when it has none.
     */
    suspend fun fetchOutline(textId: String, versionId: String? = null): TextOutline
}

/**
 * Serves the reader's text pages and in-text search from the library API.
 * The reader's text id and version id are both library edition ids.
 * Ported from Flutter `library/data/adapters/library_text_remote_datasource.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */
class LibraryTextRemote(private val library: LibraryRepository) : TextRemote {
    override suspend fun fetchTextDetails(params: TextDetailsParams): ReaderResponse = coroutineScope {
        val versionId = params.versionId
        val isSecondary = !versionId.isNullOrEmpty() && versionId != params.textId
        val loadId = if (isSecondary) versionId!! else params.textId
        val edition = library.resolveEdition(loadId)
        val tocLoad = async { tableOfContents(edition.id) }
        val text = library.getText(edition.textId)
        // The parallel reader pairs the companion with the primary's verses.
        val primary = if (isSecondary) library.resolveEdition(params.textId) else null

        val pageSize = params.size ?: TEXT_DETAILS_DEFAULT_PAGE_SIZE
        val pageDirection = params.direction ?: "next"
        val window = library.loadWindow(
            editionId = edition.id,
            direction = if (pageDirection == "previous") LibraryWindowDirection.PREVIOUS else LibraryWindowDirection.NEXT,
            size = pageSize,
            anchorSegmentId = params.segmentId,
            primaryEditionId = primary?.id,
        )
        val toc = tocLoad.await()

        // The companion edition's lines go in the translation, as the reader draws it.
        fun toSegment(segment: LibraryReaderSegment) = Segment(
            segmentId = segment.id,
            segmentNumber = segment.number,
            reference = segment.reference,
            type = SegmentType.fromApi(segment.type),
            content = if (isSecondary) null else segment.html,
            translation = if (isSecondary) Translation(textId = loadId, content = segment.html, language = text.language) else null,
        )

        val sections = if (toc.isEmpty()) {
            listOf(Section(id = edition.id, sectionNumber = 1, segments = window.segments.map(::toSegment)))
        } else {
            buildTocSections(toc, window.segments, ::toSegment, language = text.language, rootId = edition.id)
        }

        ReaderResponse(
            textDetail = textDetail(text, id = loadId, sourceLink = edition.source),
            content = Toc(id = edition.id, textId = edition.textId, sections = sections),
            size = pageSize,
            paginationDirection = pageDirection,
            currentSegmentPosition = window.currentPosition,
            lastSegmentPosition = window.lastPosition,
            totalSegments = window.totalSegments,
            isPartial = window.isPartial,
        )
    }

    override suspend fun multilingualSearch(query: String, language: String?, textId: String?): MultilingualSearchResponse = coroutineScope {
        val results = library.search(query, editionId = textId, limit = SEARCH_LIMIT)
        // A hit missing its ids cannot be opened; skip it, not the whole search.
        val byEdition = results
            .filter { it.editionId.isNotEmpty() && it.textId.isNotEmpty() }
            .groupByTo(LinkedHashMap(), LibrarySearchResult::editionId)
        val texts = byEdition.values.map { hits -> async { library.getText(hits.first().textId) } }.awaitAll()

        val sources = byEdition.entries.mapIndexed { index, (editionId, hits) ->
            val seen = HashSet<String>()
            MultilingualSourceResult(
                text = TextIndex(textId = editionId, language = texts[index].language, title = texts[index].displayTitle, publishedDate = ""),
                segmentMatches = hits.flatMap { hit ->
                    hit.segmentIds.filter(seen::add).map { segmentId ->
                        MultilingualSegmentMatch(segmentId = segmentId, content = hit.context, relevanceScore = hit.score, pechaSegmentId = segmentId)
                    }
                },
            )
        }
        MultilingualSearchResponse(query = query, searchType = "exact", sources = sources, skip = 0, limit = SEARCH_LIMIT, total = sources.size)
    }

    override suspend fun alignSegment(segmentId: String, sourceTextId: String, targetTextId: String): String? =
        library.alignSegment(segmentId = segmentId, sourceId = sourceTextId, targetId = targetTextId)

    override suspend fun fetchOutline(textId: String, versionId: String?): TextOutline {
        val isSecondary = !versionId.isNullOrEmpty() && versionId != textId
        val edition = library.resolveEdition(if (isSecondary) versionId!! else textId)
        val primary = if (isSecondary) library.resolveEdition(textId) else null
        val entries = library.getOutline(edition.id, primaryEditionId = primary?.id)
        if (entries.isEmpty()) return TextOutline.EMPTY
        val text = library.getText(edition.textId)
        return TextOutline(
            language = text.language,
            sections = entries.map { entry ->
                TextOutlineSection(
                    id = entry.id,
                    parentId = entry.parentId,
                    depth = entry.depth,
                    titles = entry.title,
                    segmentId = entry.segmentId,
                    number = entry.number,
                    endNumber = entry.endNumber,
                    opensText = entry.opensText,
                )
            },
        )
    }

    /** The text still opens when its table of contents cannot be fetched. */
    private suspend fun tableOfContents(editionId: String): List<LibraryTocSection> = try {
        library.getTableOfContents(editionId)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Table of contents for $editionId failed: $e")
        emptyList()
    }

    private fun textDetail(text: LibraryText, id: String, sourceLink: String?) = TextDetail(
        id = id,
        title = text.displayTitle,
        language = text.language,
        type = "text",
        groupId = "",
        isPublished = true,
        createdDate = "",
        updatedDate = "",
        publishedDate = "",
        publishedBy = "",
        sourceLink = sourceLink,
        license = text.license,
        parentId = text.translationOf,
    )

    private companion object {
        const val TAG = "LibraryTextRemote"
        const val SEARCH_LIMIT = 50
    }
}
