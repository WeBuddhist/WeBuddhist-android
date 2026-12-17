package org.pecha.app.core.library

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.json.string
import org.pecha.app.core.network.RequestFlags

/*
 * One call per library endpoint, parsed into the library models. Ported
 * from Flutter `library/data/datasource/library_remote_datasource.dart`
 * (WeBuddhist-app 19a2d0e2a). Failures throw the `AppException` the error
 * interceptor made (a 404 is `NotFoundException`); the repository decides
 * which of them mean "none". Fakes implement this in tests.
 */
interface LibraryRemote {
    /**
     * [tagGroups] are sent as repeated `tag_id` keys: a text must match every
     * group (AND) and at least one of the comma-separated ids inside a group
     * (OR), so `["A,B", "C"]` is `(A OR B) AND C`. Ids must be non-empty, or
     * the library answers 422.
     *
     * [title] filters by title and must be at least two characters.
     *
     * Only [LibraryLicense.allowed] texts are listed: copyrighted ones are not.
     */
    suspend fun fetchTexts(
        tagGroups: List<String>,
        language: String? = null,
        title: String? = null,
        limit: Int = 20,
        offset: Int = 0,
        noCache: Boolean = false,
    ): LibraryTextPage

    suspend fun fetchText(textId: String): LibraryText

    suspend fun fetchEdition(editionId: String): LibraryEdition

    /** The stored transliterations that render [editionId], with their script, audience and staleness. */
    suspend fun fetchTransliterations(editionId: String): List<LibraryEdition>

    suspend fun fetchEditionSegments(editionId: String, limit: Int = 500, offset: Int = 0): LibrarySegmentPage

    suspend fun fetchEditionContent(editionId: String, spanStart: Int, spanEnd: Int): String

    suspend fun fetchAlignments(sourceEditionId: String, targetEditionId: String, limit: Int = 500, offset: Int = 0): LibraryAlignmentPage

    suspend fun fetchTableOfContents(editionId: String): List<LibraryTableOfContents>

    suspend fun fetchYigchungs(editionId: String): List<LibraryYigchung>

    suspend fun fetchSegment(segmentId: String): LibrarySegment

    /** Only [LibraryLicense.allowed] texts' segments; the library filters before paging. */
    suspend fun fetchRelatedSegments(segmentId: String, limit: Int = 20, offset: Int = 0): LibrarySegmentPage

    suspend fun fetchSegmentContent(segmentId: String): String

    suspend fun fetchLanguages(): List<LibraryLanguage>

    /** Recordings that follow [editionId]; only these can highlight its verses. */
    suspend fun fetchEditionRecordings(editionId: String): List<LibraryRecording>

    /** Every performance of [textId], including ones not linked to an edition. */
    suspend fun fetchTextAudios(textId: String): List<LibraryAudio>

    /** One performance's files. */
    suspend fun fetchAudioRecordings(audioId: String): List<LibraryRecording>

    /** A presigned link to [recordingId]'s file. Never cached: it expires. */
    suspend fun fetchRecordingAudioUrl(recordingId: String): LibraryAudioUrl

    suspend fun searchContent(
        query: String,
        textId: String? = null,
        editionId: String? = null,
        limit: Int = 50,
        searchType: String = "exact",
    ): List<LibrarySearchResult>
}

/** [LibraryRemote] over the library's Retrofit API. */
class ApiLibraryRemote(private val api: LibraryV2Api) : LibraryRemote {
    override suspend fun fetchTexts(
        tagGroups: List<String>,
        language: String?,
        title: String?,
        limit: Int,
        offset: Int,
        noCache: Boolean,
    ): LibraryTextPage = LibraryTextPage.fromJson(
        api.texts(
            language = language?.ifEmpty { null },
            title = title?.ifEmpty { null },
            tagGroups = tagGroups,
            licenses = LibraryLicense.allowed,
            limit = limit,
            offset = offset,
            flags = RequestFlags(noCache = noCache),
        ),
    )

    override suspend fun fetchText(textId: String): LibraryText =
        LibraryText.fromJson(api.text(textId)) ?: throw unreadable("/v2/texts/{id}")

    override suspend fun fetchEdition(editionId: String): LibraryEdition =
        LibraryEdition.fromJson(api.edition(editionId)) ?: throw unreadable("/v2/editions/{id}")

    override suspend fun fetchTransliterations(editionId: String): List<LibraryEdition> =
        api.transliterations(editionId).objects().mapNotNull(LibraryEdition::fromJson)

    override suspend fun fetchEditionSegments(editionId: String, limit: Int, offset: Int): LibrarySegmentPage =
        LibrarySegmentPage.fromJson(api.editionSegments(editionId, limit, offset))

    override suspend fun fetchEditionContent(editionId: String, spanStart: Int, spanEnd: Int): String =
        content(api.editionContent(editionId, spanStart, spanEnd), "/v2/editions/{id}/content")

    override suspend fun fetchAlignments(sourceEditionId: String, targetEditionId: String, limit: Int, offset: Int): LibraryAlignmentPage =
        LibraryAlignmentPage.fromJson(api.alignments(sourceEditionId, targetEditionId, limit, offset))

    override suspend fun fetchTableOfContents(editionId: String): List<LibraryTableOfContents> =
        api.tableOfContents(editionId).objects().map(LibraryTableOfContents::fromJson)

    override suspend fun fetchYigchungs(editionId: String): List<LibraryYigchung> =
        api.yigchungs(editionId).objects().map(LibraryYigchung::fromJson)

    override suspend fun fetchSegment(segmentId: String): LibrarySegment =
        LibrarySegment.fromJson(api.segment(segmentId)) ?: throw unreadable("/v2/segments/{id}")

    override suspend fun fetchRelatedSegments(segmentId: String, limit: Int, offset: Int): LibrarySegmentPage =
        LibrarySegmentPage.fromJson(api.relatedSegments(segmentId, LibraryLicense.allowed, limit, offset))

    override suspend fun fetchSegmentContent(segmentId: String): String =
        content(api.segmentContent(segmentId), "/v2/segments/{id}/content")

    override suspend fun fetchLanguages(): List<LibraryLanguage> =
        api.languages().objects().map(LibraryLanguage::fromJson)

    override suspend fun fetchEditionRecordings(editionId: String): List<LibraryRecording> =
        api.editionRecordings(editionId).objects().mapNotNull(LibraryRecording::fromJson)

    override suspend fun fetchTextAudios(textId: String): List<LibraryAudio> =
        api.textAudios(textId).objects().mapNotNull(LibraryAudio::fromJson)

    override suspend fun fetchAudioRecordings(audioId: String): List<LibraryRecording> =
        api.audioRecordings(audioId).objects().mapNotNull(LibraryRecording::fromJson)

    /**
     * `content/url` first, as the library spec serves it; `audio-url`
     * (Flutter's path, which the backend may bring back) when that one is
     * not found. If both are missing, the first 404 is thrown.
     */
    override suspend fun fetchRecordingAudioUrl(recordingId: String): LibraryAudioUrl {
        val fresh = RequestFlags(noCache = true)
        val json = try {
            api.recordingContentUrl(recordingId, fresh)
        } catch (notFound: NotFoundException) {
            try {
                api.recordingAudioUrl(recordingId, fresh)
            } catch (_: NotFoundException) {
                throw notFound
            }
        }
        return LibraryAudioUrl.fromJson(json)
    }

    override suspend fun searchContent(
        query: String,
        textId: String?,
        editionId: String?,
        limit: Int,
        searchType: String,
    ): List<LibrarySearchResult> =
        api.searchContent(query, searchType, limit, textId, editionId).objects().map(LibrarySearchResult::fromJson)

    private fun JsonArray.objects(): List<JsonObject> = filterIsInstance<JsonObject>()

    private fun unreadable(endpoint: String) = IllegalStateException("Unexpected $endpoint payload: no id")

    /** Content endpoints return a bare JSON string; an object with `content` is read too. */
    private fun content(element: JsonElement, endpoint: String): String = when {
        element is JsonPrimitive && element.isString -> element.content
        element is JsonObject && element.string("content") != null -> element.string("content")!!
        else -> throw IllegalStateException("Unexpected $endpoint payload type")
    }
}
