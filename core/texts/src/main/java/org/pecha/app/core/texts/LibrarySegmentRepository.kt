package org.pecha.app.core.texts

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.pecha.app.core.library.LibraryRelatedEdition
import org.pecha.app.core.library.LibraryRepository

/**
 * Segment panels (commentaries, versions, root text, info) served by the
 * library API. Each card is one edition with all its aligned segments.
 * Throws, as Flutter's does; the reader's view models catch. Ported from
 * Flutter `library/data/adapters/library_segment_repository.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */
class LibrarySegmentRepository(private val library: LibraryRepository) {
    suspend fun getSegmentWithTextDetails(segmentId: String): SegmentDetailWithText {
        val segment = library.getSegment(segmentId)
        val content = library.loadResourceContent(segment)
        val title = segment.textId?.let { library.getText(it).displayTitle }.orEmpty()
        return SegmentDetailWithText(id = segmentId, content = content.html, textTitle = title)
    }

    /** The library has no videos or sheets; counts are editions, not segments. */
    suspend fun getSegmentInfo(segmentId: String): SegmentInfo {
        val resources = library.loadSegmentResources(segmentId)
        return SegmentInfo(
            segmentId = segmentId,
            textId = "",
            translations = resources.translations.size,
            translationEditionIds = resources.translations.map { it.editionId },
            relatedText = SegmentRelatedTextInfo(
                commentaries = resources.commentaryEditionCount,
                rootText = resources.rootTexts.size,
                hasRootText = resources.hasRootWork,
            ),
            resources = SegmentResourcesInfo(sheets = 0),
            videos = emptyList(),
        )
    }

    suspend fun getSegmentCommentaries(segmentId: String): SegmentCommentaryResponse = coroutineScope {
        val resources = library.loadSegmentResources(segmentId)
        SegmentCommentaryResponse(
            parentSegment = ParentSegment(segmentId = segmentId, content = ""),
            commentaries = resources.commentaries.map { async { commentary(it) } }.awaitAll(),
        )
    }

    suspend fun getSegmentTranslations(segmentId: String): SegmentTranslationResponse =
        translations(segmentId, library.loadSegmentResources(segmentId).translations)

    /** Editions of the root work, when the open text is a commentary or a translation of one; empty otherwise. */
    suspend fun getSegmentRootTexts(segmentId: String): SegmentTranslationResponse =
        translations(segmentId, library.loadSegmentResources(segmentId).rootTexts)

    private suspend fun translations(segmentId: String, editions: List<LibraryRelatedEdition>) = coroutineScope {
        val contents = editions.map { async { library.loadEditionContent(it) } }.awaitAll()
        SegmentTranslationResponse(
            parentSegment = ParentSegment(segmentId = segmentId, content = ""),
            translations = editions.mapIndexed { i, edition ->
                SegmentTranslation(
                    textId = edition.textId,
                    editionId = edition.editionId,
                    title = edition.title,
                    language = edition.language,
                    source = contents[i].source,
                    license = edition.text?.license,
                    segments = contents[i].htmls.mapIndexed { j, html -> TranslationSegment(id = edition.segments[j].id, content = html) },
                )
            },
        )
    }

    private suspend fun commentary(edition: LibraryRelatedEdition): SegmentCommentary = coroutineScope {
        val content = async { library.loadEditionContent(edition) }
        val nested = edition.translations.map { async { commentary(it) } }.awaitAll()
        val htmls = content.await().htmls
        SegmentCommentary(
            textId = edition.textId,
            title = edition.title,
            language = edition.language,
            count = htmls.size,
            source = content.await().source,
            license = edition.text?.license,
            segments = htmls.mapIndexed { j, html -> MappedSegment(segmentId = edition.segments[j].id, content = html) },
            translations = nested,
        )
    }
}
