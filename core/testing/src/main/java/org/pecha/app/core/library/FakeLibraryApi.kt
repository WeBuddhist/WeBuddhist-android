package org.pecha.app.core.library

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.network.RequestFlags

/**
 * The library API answered by path, as Flutter's `LibraryTestServer`
 * (`test/features/library/library_test_server.dart`): a path with no route
 * is a 404 ([NotFoundException]), every request is recorded, and a path in
 * [gates] is not answered until its gate completes.
 */
class FakeLibraryApi(routes: Map<String, (Request) -> Reply> = emptyMap()) : LibraryV2Api {
    data class Request(val path: String, val query: Map<String, List<String>>, val flags: RequestFlags? = null) {
        fun int(name: String): Int = query.getValue(name).single().toInt()
    }

    data class Reply(val body: JsonElement, val code: Int = 200)

    val routes: MutableMap<String, (Request) -> Reply> = routes.toMutableMap()
    val requests = mutableListOf<Request>()
    val gates = mutableMapOf<String, CompletableDeferred<Unit>>()

    fun count(path: String) = requests.count { it.path == path }

    /** A repository over this API whose shared loads run on [test]'s virtual clock. */
    fun repository(
        test: TestScope,
        segmentPageSize: Int = 500,
        relatedPageSize: Int = 20,
        maxPages: Int = 1000,
        segmentCacheSize: Int = 6,
        yigchungTimeout: Duration = 5.seconds,
    ): LibraryRepository {
        val dispatcher = StandardTestDispatcher(test.testScheduler)
        return LibraryRepository(
            remote = ApiLibraryRemote(this),
            // Not `backgroundScope`: a failed load there would fail the test.
            scope = CoroutineScope(SupervisorJob() + dispatcher),
            compute = dispatcher,
            segmentPageSize = segmentPageSize,
            relatedPageSize = relatedPageSize,
            maxPages = maxPages,
            segmentCacheSize = segmentCacheSize,
            yigchungTimeout = yigchungTimeout,
        )
    }

    private suspend fun handle(path: String, query: Map<String, Any?> = emptyMap(), flags: RequestFlags? = null): JsonElement {
        val request = Request(
            path,
            query.mapNotNull { (k, v) ->
                when (v) {
                    null -> null
                    is List<*> -> k to v.map { it.toString() }
                    else -> k to listOf(v.toString())
                }
            }.toMap(),
            flags,
        )
        requests += request
        gates[path]?.await()
        val route = routes[path] ?: throw NotFoundException("missing")
        val reply = route(request)
        when (reply.code) {
            in 200..299 -> return reply.body
            404 -> throw NotFoundException("missing")
            else -> throw ServerException("boom", reply.code)
        }
    }

    private suspend fun obj(path: String, query: Map<String, Any?> = emptyMap(), flags: RequestFlags? = null) = handle(path, query, flags) as JsonObject

    private suspend fun arr(path: String, query: Map<String, Any?> = emptyMap()) = handle(path, query) as JsonArray

    override suspend fun texts(language: String?, title: String?, tagGroups: List<String>, licenses: List<String>, limit: Int, offset: Int, flags: RequestFlags) =
        obj("/v2/texts", mapOf("language" to language, "title" to title, "tag_id" to tagGroups, "license" to licenses, "limit" to limit, "offset" to offset), flags)

    override suspend fun text(textId: String) = obj("/v2/texts/$textId")

    override suspend fun edition(editionId: String) = obj("/v2/editions/$editionId")

    override suspend fun transliterations(editionId: String) = arr("/v2/editions/$editionId/transliterations")

    override suspend fun editionSegments(editionId: String, limit: Int, offset: Int) =
        obj("/v2/editions/$editionId/segmentation/segments", mapOf("limit" to limit, "offset" to offset))

    override suspend fun editionContent(editionId: String, spanStart: Int, spanEnd: Int) =
        handle("/v2/editions/$editionId/content", mapOf("span_start" to spanStart, "span_end" to spanEnd))

    override suspend fun alignments(sourceEditionId: String, targetEditionId: String, limit: Int, offset: Int) =
        obj("/v2/editions/$sourceEditionId/alignments/$targetEditionId", mapOf("limit" to limit, "offset" to offset))

    override suspend fun tableOfContents(editionId: String) = arr("/v2/editions/$editionId/table-of-contents")

    override suspend fun yigchungs(editionId: String) = arr("/v2/editions/$editionId/yigchungs")

    override suspend fun segment(segmentId: String) = obj("/v2/segments/$segmentId")

    override suspend fun relatedSegments(segmentId: String, licenses: List<String>, limit: Int, offset: Int) =
        obj("/v2/segments/$segmentId/related", mapOf("license" to licenses, "limit" to limit, "offset" to offset))

    override suspend fun segmentContent(segmentId: String) = handle("/v2/segments/$segmentId/content")

    override suspend fun languages() = arr("/v2/languages")

    override suspend fun editionRecordings(editionId: String) = arr("/v2/editions/$editionId/recordings")

    override suspend fun textAudios(textId: String) = arr("/v2/texts/$textId/audios")

    override suspend fun audioRecordings(audioId: String) = arr("/v2/audios/$audioId/recordings")

    override suspend fun recordingContentUrl(recordingId: String, flags: RequestFlags) = obj("/v2/recordings/$recordingId/content/url", flags = flags)

    override suspend fun recordingAudioUrl(recordingId: String, flags: RequestFlags) = obj("/v2/recordings/$recordingId/audio-url", flags = flags)

    override suspend fun searchContent(query: String, searchType: String, limit: Int, textId: String?, editionId: String?) =
        arr("/v2/content-search", mapOf("query" to query, "search_type" to searchType, "limit" to limit, "text_id" to textId, "edition_id" to editionId))
}

// Payload builders, as Flutter's `library_test_server.dart`.

/** Any of null, String, Number, Boolean, List and Map as JSON. */
fun jsonOf(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is List<*> -> JsonArray(value.map(::jsonOf))
    is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to jsonOf(v) })
    else -> error("Not JSON: $value")
}

fun ok(value: Any?, code: Int = 200) = FakeLibraryApi.Reply(jsonOf(value), code)

fun segmentJson(id: String, reference: String?, lines: List<List<Int>>, textId: String? = null, editionId: String? = null): Map<String, Any?> =
    buildMap {
        put("id", id)
        put("type", "verse")
        put("reference", reference)
        put("lines", lines.map { mapOf("start" to it[0], "end" to it[1]) })
        textId?.let { put("text_id", it) }
        editionId?.let { put("edition_id", it) }
    }

fun textJson(
    id: String,
    language: String = "bo",
    translationOf: String? = null,
    commentaryOf: String? = null,
    editions: List<String> = emptyList(),
    translations: List<String> = emptyList(),
    tagIds: List<String> = emptyList(),
): Map<String, Any?> = mapOf(
    "id" to id,
    "title" to mapOf(language to "Title $id"),
    "language" to language,
    "commentary_of" to commentaryOf,
    "translation_of" to translationOf,
    "license" to "public",
    "editions" to editions,
    "translations" to translations,
    "commentaries" to emptyList<String>(),
    "tag_ids" to tagIds,
)

/** One pair of an alignment page: segment [sourceId] to segment [targetId]. */
fun alignmentJson(sourceId: String, targetId: String) = mapOf(
    "source_segment" to segmentJson(sourceId, null, emptyList()),
    "target_segment" to segmentJson(targetId, null, emptyList()),
)

fun pageJson(items: List<Any?>, hasMore: Boolean = false, offset: Int = 0, limit: Int = 500) =
    mapOf("items" to items, "has_more" to hasMore, "offset" to offset, "limit" to limit)

/** Three verses at [0,3) [3,6) [6,9) with references 1..3. */
fun threeVerses(prefix: String) = listOf(
    segmentJson("${prefix}1", "1", listOf(listOf(0, 3))),
    segmentJson("${prefix}2", "2", listOf(listOf(3, 6))),
    segmentJson("${prefix}3", "3", listOf(listOf(6, 9))),
)

/** [content] cut by the request's span, in code points. */
fun FakeLibraryApi.Request.slice(content: String): String {
    val runes = libraryContentRunes(content)
    val start = int("span_start")
    return String(runes, start, int("span_end") - start)
}
