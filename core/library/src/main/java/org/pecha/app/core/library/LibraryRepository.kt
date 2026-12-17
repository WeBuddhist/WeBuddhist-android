package org.pecha.app.core.library

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import org.pecha.app.core.error.NotFoundException

/** Which way [LibraryRepository.loadWindow] pages from its anchor. */
enum class LibraryWindowDirection { NEXT, PREVIOUS }

/**
 * Composes the library API calls into what the reader and chant list need.
 * Ported from Flutter `library/data/repositories/library_repository.dart`
 * (WeBuddhist-app 19a2d0e2a).
 *
 * Library metadata never changes, so each id is fetched once per process;
 * the large per-edition and per-segment results are capped (see [Memo]).
 * Shared loads run in [scope], so callers asking at once share one request
 * and a load a caller stops waiting for still finishes for the next one.
 */
class LibraryRepository(
    private val remote: LibraryRemote,
    private val scope: CoroutineScope,
    /** Where verses are cut from content: a whole text is thousands of them. */
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    val segmentPageSize: Int = 500,
    val relatedPageSize: Int = 20,
    /** Upper bound on pages walked for one list (500,000 segments at 500). */
    val maxPages: Int = 1000,
    /** Editions whose full segment list stays in memory; the parallel reader needs two at once. */
    val segmentCacheSize: Int = 6,
    /** Chants whose recording lists stay in memory. */
    val recordingCacheSize: Int = 100,
    /** How long a page waits for its yigchung marks before opening without. */
    val yigchungTimeout: Duration = 5.seconds,
) {
    private val texts = Memo<LibraryText>()
    private val editions = Memo<LibraryEdition>()
    private val segments = Memo<List<LibrarySegment>>(segmentCacheSize)
    private val families = Memo<List<LibraryText>>()
    private val resources = Memo<LibrarySegmentResources>(200)
    private val resolvedEditions = Memo<LibraryEdition>()
    private val tocs = Memo<List<LibraryTocSection>>(segmentCacheSize)
    private val yigchungs = Memo<List<LibraryLineSpan>>(segmentCacheSize)
    private val alignments = Memo<Map<String, List<String>>>(segmentCacheSize)
    private val recordings = Memo<List<LibraryRecording>>(recordingCacheSize)
    private val transliterations = Memo<List<LibraryEdition>>()

    /** The one on screen and the ones the reader just switched between. */
    private val transliterationLines = Memo<Map<String, String>>(TRANSLITERATION_LINES_CACHE_SIZE)

    /** Coverage by `original>translation`: a number each, so not capped. */
    private val coverages = Memo<Double>()
    private val languageNames = Memo<Map<String, String>>()

    /** [tagGroups]: AND between groups, OR within one (see [LibraryRemote.fetchTexts]). */
    suspend fun fetchChants(
        tagGroups: List<String>,
        language: String? = null,
        title: String? = null,
        limit: Int,
        offset: Int,
        noCache: Boolean = false,
    ): LibraryTextPage = remote.fetchTexts(tagGroups, language, title, limit, offset, noCache)

    suspend fun getText(textId: String): LibraryText = texts.get(textId) { remote.fetchText(textId) }

    suspend fun getEdition(editionId: String): LibraryEdition = editions.get(editionId) { remote.fetchEdition(editionId) }

    /**
     * Ids handed to the reader are edition ids; a text id still resolves to
     * that text's first edition so older links keep working.
     *
     * A stored transliteration is never read on its own: its id resolves to
     * the edition it renders, which offers it as a way to show the original.
     */
    suspend fun resolveEdition(id: String): LibraryEdition = resolvedEditions.get(id) {
        try {
            val edition = getEdition(id)
            val rendered = edition.transliterationOf?.editionId
            return@get if (rendered == null || rendered == id) edition else getEdition(rendered)
        } catch (e: NotFoundException) {
            // Not an edition: an older link's text id.
        }
        val text = try {
            getText(id)
        } catch (e: NotFoundException) {
            throw NotFoundException("Edition $id not found")
        }
        val editionId = text.primaryEditionId ?: throw NotFoundException("Text $id has no edition")
        getEdition(editionId)
    }

    suspend fun getSegment(segmentId: String): LibrarySegment = remote.fetchSegment(segmentId)

    /**
     * Recordings of the chant [id] (an edition id, or a text id from older
     * links). Those that follow the edition come first: only they can
     * highlight its verses. Then the text's other performances, which play
     * without highlighting. Empty when the text has none.
     */
    suspend fun getChantRecordings(id: String): List<LibraryRecording> = recordings.get(id) {
        val edition = resolveEdition(id)
        val own = emptyIfNotFound { remote.fetchEditionRecordings(edition.id) }
        val text = textOrNull(edition.textId)
        val covered = own.map { it.audioId }.toSet()
        val missing = text?.audioIds.orEmpty().filterNot { it in covered }
        if (missing.isEmpty()) return@get own
        val more = coroutineScope {
            missing.map { audioId -> async { emptyIfNotFound { remote.fetchAudioRecordings(audioId) } } }.awaitAll()
        }
        val seen = own.map { it.id }.toMutableSet()
        own + more.flatten().filter { seen.add(it.id) }
    }

    /**
     * Whether the chant [id] has any recording, from its text's performance
     * list alone, so a list of chants can be sorted without a call per
     * recording. Errors count as none.
     */
    suspend fun hasChantRecordings(id: String): Boolean = try {
        val edition = resolveEdition(id)
        textOrNull(edition.textId)?.audioIds?.isNotEmpty() ?: false
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Every performance of [textId], with titles and performers. */
    suspend fun getTextAudios(textId: String): List<LibraryAudio> = emptyIfNotFound { remote.fetchTextAudios(textId) }

    /** A fresh presigned link for [recordingId]. Not memoized: it expires, and a player that hits an error asks for a new one. */
    suspend fun getRecordingAudioUrl(recordingId: String): String {
        val result = remote.fetchRecordingAudioUrl(recordingId)
        if (result.url.isEmpty()) throw NotFoundException("Recording $recordingId has no audio url")
        return result.url
    }

    private suspend fun textOrNull(textId: String): LibraryText? {
        if (textId.isEmpty()) return null
        return try {
            getText(textId)
        } catch (e: NotFoundException) {
            null
        }
    }

    suspend fun search(query: String, textId: String? = null, editionId: String? = null, limit: Int = 50): List<LibrarySearchResult> =
        remote.searchContent(query, textId, editionId, limit)

    /** Language code to display name, from `/v2/languages`. */
    suspend fun getLanguageNames(): Map<String, String> =
        languageNames.get("all") { remote.fetchLanguages().associate { it.code to it.name } }

    /**
     * The stored transliterations that render [id]'s edition (an edition id,
     * or a text id from older links), as the library sorts them: by script,
     * then by who they are written for. Empty when it has none, which costs
     * no request: the edition itself says so.
     */
    suspend fun getTransliterations(id: String): List<LibraryEdition> {
        val edition = resolveEdition(id)
        if (edition.transliterations.isEmpty()) return emptyList()
        return transliterations.get(edition.id) {
            remote.fetchTransliterations(edition.id).filter { it.transliterationOf?.editionId == edition.id }
        }
    }

    /**
     * The lines of [transliterationId] for each verse of [editionId], as
     * HTML keyed by the verse's own segment id. A transliteration segment
     * carries the `reference` of the verse it renders, so the two are matched
     * by it. A verse with no counterpart (a yig-chung instruction) has no
     * entry, and a reference the edition no longer has (a transliteration
     * gone stale) is left out.
     */
    suspend fun getTransliterationLines(editionId: String, transliterationId: String): Map<String, String> =
        transliterationLines.get("$editionId>$transliterationId") {
            coroutineScope {
                val source = async { getEditionSegments(editionId) }
                // Not kept with the reader's editions: it would push one of them out.
                val lines = fetchEditionSegments(transliterationId)
                val verses = source.await()
                if (lines.isEmpty()) return@coroutineScope emptyMap()
                val spanStart = lines.minOf { it.spanStart!! }
                val spanEnd = lines.maxOf { it.spanEnd!! }
                val content = remote.fetchEditionContent(transliterationId, spanStart, spanEnd)
                val byReference = lines.filter { it.reference.isNotEmpty() }.associateBy { it.reference }
                withContext(compute) {
                    // Decoded once for the whole text, not again for each verse.
                    val runes = libraryContentRunes(content)
                    buildMap {
                        for (verse in verses) {
                            val match = byReference[verse.reference] ?: continue
                            val html = sliceLibraryRunesHtml(runes, match.lines, spanStart)
                            if (html.isNotEmpty()) put(verse.id, html)
                        }
                    }
                }
            }
        }

    /** Every segment of [editionId] that has lines, in reading order. */
    suspend fun getEditionSegments(editionId: String): List<LibrarySegment> =
        segments.get(editionId) { fetchEditionSegments(editionId) }

    private suspend fun fetchEditionSegments(editionId: String): List<LibrarySegment> =
        fetchAllPages({ offset -> remote.fetchEditionSegments(editionId, segmentPageSize, offset) }) { it.id }
            .filter { it.lines.isNotEmpty() }

    /** Headings of [editionId]'s table of contents; empty when it has none. */
    suspend fun getTableOfContents(editionId: String): List<LibraryTocSection> = tocs.get(editionId) {
        val all = try {
            remote.fetchTableOfContents(editionId)
        } catch (e: NotFoundException) {
            return@get emptyList()
        }
        all.firstOrNull { it.sections.isNotEmpty() }?.sections.orEmpty()
    }

    /**
     * [editionId]'s table of contents placed on its verses, in reading
     * order, numbered as the reader numbers them. With [primaryEditionId]
     * (the parallel reader's primary) the verses are numbered like its own,
     * as [loadWindow] pairs them, so the two editions' headings line up.
     * Empty when the edition has no table of contents.
     */
    suspend fun getOutline(editionId: String, primaryEditionId: String? = null): List<LibraryOutlineEntry> {
        val toc = getTableOfContents(editionId)
        if (toc.isEmpty()) return emptyList()
        val (verses, numbers) = numbered(editionId, primaryEditionId, getEditionSegments(editionId))
        return buildTocOutline(
            toc,
            verses.indices.mapNotNull { i -> verses[i].spanStart?.let { LibraryOutlineVerse(verses[i].id, it, numbers[i]) } },
        )
    }

    /** Spans of [editionId]'s yigchung (small text) runs, sorted by start; empty when it has none. */
    suspend fun getYigchungs(editionId: String): List<LibraryLineSpan> = yigchungs.get(editionId) {
        val marks = try {
            remote.fetchYigchungs(editionId)
        } catch (e: NotFoundException) {
            return@get emptyList()
        }
        marks.map { it.span }.sortedBy { it.start }
    }

    /** Segment ids of [targetEditionId] aligned to each segment of [sourceEditionId], in reading order; empty when the pair has none. */
    suspend fun getAlignment(sourceEditionId: String, targetEditionId: String): Map<String, List<String>> =
        alignments.get("$sourceEditionId>$targetEditionId") { fetchAlignment(sourceEditionId, targetEditionId) }

    private suspend fun fetchAlignment(sourceEditionId: String, targetEditionId: String): Map<String, List<String>> {
        val pairs = try {
            fetchAllPages({ offset -> remote.fetchAlignments(sourceEditionId, targetEditionId, segmentPageSize, offset) }) {
                "${it.source.id}>${it.target.id}"
            }
        } catch (e: NotFoundException) {
            return emptyMap()
        }
        val targets = LinkedHashMap<String, MutableList<String>>()
        for (pair in pairs) targets.getOrPut(pair.source.id) { mutableListOf() } += pair.target.id
        return targets
    }

    /** [editionId]'s marks, or null when they fail; never throws. */
    private suspend fun yigchungsOrNull(editionId: String): List<LibraryLineSpan>? = try {
        getYigchungs(editionId)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * Every version of [textId]'s work: the root first, then translations
     * level by level. Translations chain (English of a Tibetan that is itself
     * a translation of a Sanskrit root), so the walk goes up to the top and
     * back down through each text's translations.
     */
    suspend fun getTextFamily(textId: String): List<LibraryText> {
        val chain = translationChain(getText(textId))
        val root = chain.last()
        val family = families.get(root.id) {
            val members = mutableListOf(root)
            val seen = mutableSetOf(root.id)
            var level = listOf(root)
            while (level.isNotEmpty() && seen.size < MAX_FAMILY_SIZE) {
                val ids = level.flatMap { it.translations }.filter { seen.add(it) }
                level = coroutineScope { ids.map { async { getText(it) } }.awaitAll() }
                members += level
            }
            members
        }
        // A text its parent does not list still belongs with its chain.
        val missing = chain.filter { it !in family }
        return if (missing.isEmpty()) family else family + missing.reversed()
    }

    /** [text], the text it translates, and so on up to the root, which is last. A missing or cyclic parent ends the chain. */
    private suspend fun translationChain(text: LibraryText, maxLength: Int = MAX_CHAIN_LENGTH): List<LibraryText> {
        val chain = mutableListOf(text)
        val seen = mutableSetOf(text.id)
        var current = text
        while (current.isTranslation && chain.size < maxLength) {
            val parentId = current.translationOf!!
            if (!seen.add(parentId)) break
            current = try {
                getText(parentId)
            } catch (e: NotFoundException) {
                break
            }
            chain += current
        }
        return chain
    }

    /**
     * One page of [editionId]. [LibraryWindowDirection.NEXT] starts at the
     * anchor (first page when null); [LibraryWindowDirection.PREVIOUS] ends
     * just before it. Positions are 1-based. With [primaryEditionId] (the
     * parallel reader's primary) the page holds only the verses aligned to
     * it, numbered like it, and an anchor from it is mapped across.
     */
    suspend fun loadWindow(
        editionId: String,
        direction: LibraryWindowDirection,
        size: Int,
        anchorSegmentId: String? = null,
        primaryEditionId: String? = null,
    ): LibraryContentWindow = coroutineScope {
        val (verses, numbers) = numbered(editionId, primaryEditionId, getEditionSegments(editionId))
        val total = verses.size
        var anchorIndex = if (anchorSegmentId == null) -1 else verses.indexOfFirst { it.id == anchorSegmentId }
        if (anchorIndex < 0 && anchorSegmentId != null) {
            anchorIndex = foreignAnchorIndex(anchorSegmentId, primaryEditionId, verses, editionId)
        }

        val start: Int
        val end: Int
        if (direction == LibraryWindowDirection.PREVIOUS) {
            end = maxOf(anchorIndex, 0)
            start = maxOf(end - size, 0)
        } else {
            start = maxOf(anchorIndex, 0)
            end = minOf(start.toLong() + size, total.toLong()).toInt()
        }
        val page = verses.subList(start, end)
        if (page.isEmpty()) {
            return@coroutineScope LibraryContentWindow(editionId, emptyList(), start + 1, end, total)
        }

        val spanStart = page.first().spanStart!!
        val spanEnd = page.last().spanEnd!!
        // Marks load alongside the content and get [yigchungTimeout] in all;
        // ones that land while the content is still loading are kept. A slow
        // fetch keeps going (in [scope]) so later pages get them.
        val timer = async { delay(yigchungTimeout) }
        val marksLoad = async { yigchungsOrNull(editionId) }
        val content = remote.fetchEditionContent(editionId, spanStart, spanEnd)
        val loaded = select {
            // Listed first, so marks already there win over a timer already up.
            marksLoad.onAwait { it }
            timer.onAwait { null }
        }
        timer.cancel()
        marksLoad.cancel()
        val marks = loaded.orEmpty().filter { it.end > spanStart && it.start < spanEnd }

        val segments = withContext(compute) {
            // Decoded once and each verse given only the marks it holds: a whole
            // text cut verse by verse from the whole content and every mark
            // would hold the app up for minutes.
            val runes = libraryContentRunes(content)
            val marksIn = marksIndex(marks)
            (start until end).map { i ->
                val verse = verses[i]
                LibraryReaderSegment(
                    id = verse.id,
                    reference = verse.reference,
                    type = verse.type,
                    number = numbers[i],
                    lines = sliceLibraryRunesLines(runes, verse.lines, spanStart),
                    spanStart = verse.spanStart!!,
                    spanEnd = verse.spanEnd!!,
                    markedHtml = sliceLibraryRunesHtml(runes, verse.lines, spanStart, marksIn(verse)),
                )
            }
        }
        LibraryContentWindow(editionId, segments, start + 1, end, total, isPartial = loaded == null)
    }

    /**
     * The id in [targetId]'s edition of [segmentId]'s counterpart in
     * [sourceId]'s, paired the way [loadWindow] pairs the parallel reader.
     * Both ids may be text or edition ids. Null when they are editions of
     * unrelated texts (verse numbers would match by accident) or the verse has
     * no counterpart.
     */
    suspend fun alignSegment(segmentId: String, sourceId: String, targetId: String): String? {
        val source = resolveEdition(sourceId)
        val target = resolveEdition(targetId)
        if (source.id == target.id) return segmentId
        if (source.textId != target.textId) {
            val family = getTextFamily(target.textId)
            if (family.none { it.id == source.textId }) return null
        }
        val verses = getEditionSegments(target.id)
        val index = alignedIndex(source.id, segmentId, target.id, verses)
        return if (index < 0) null else verses[index].id
    }

    /**
     * Places an anchor that is not in [target]: by verse number from
     * [anchorEditionId], else from the segment's own edition (a bookmark or
     * search hit of a translation whose root is now the primary). -1 when it
     * cannot be placed.
     */
    private suspend fun foreignAnchorIndex(
        segmentId: String,
        anchorEditionId: String?,
        target: List<LibrarySegment>,
        targetEditionId: String,
    ): Int {
        if (anchorEditionId != null && anchorEditionId != targetEditionId) {
            val index = alignedIndex(anchorEditionId, segmentId, targetEditionId, target, orNext = true)
            if (index >= 0) return index
        }
        val sourceEditionId = try {
            getSegment(segmentId).editionId
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return -1
        }
        if (sourceEditionId == null || sourceEditionId == targetEditionId || sourceEditionId == anchorEditionId) return -1
        return alignedIndex(sourceEditionId, segmentId, targetEditionId, target, orNext = true)
    }

    /**
     * Index in [target] of [segmentId]'s counterpart: by the alignment, else
     * by verse number. [orNext] settles for the nearest later verse with one,
     * else the nearest earlier, so a late anchor stays near the verse.
     */
    private suspend fun alignedIndex(
        editionId: String,
        segmentId: String,
        targetEditionId: String,
        target: List<LibrarySegment>,
        orNext: Boolean = false,
    ): Int {
        val source = getEditionSegments(editionId)
        val sourceIndex = source.indexOfFirst { it.id == segmentId }
        if (sourceIndex < 0) return -1
        val aligned = alignedIds(editionId, targetEditionId)
        if (aligned.isEmpty()) {
            val number = segmentNumbers(source)[sourceIndex]
            val numbers = segmentNumbers(target)
            val exact = numbers.indexOf(number)
            if (exact >= 0 || !orNext) return exact
            var next = -1
            var previous = -1
            numbers.forEachIndexed { i, n ->
                if (n > number && (next < 0 || n < numbers[next])) next = i
                if (n < number && (previous < 0 || n > numbers[previous])) previous = i
            }
            return if (next >= 0) next else previous
        }
        val indexOf = target.withIndex().associate { (i, s) -> s.id to i }
        fun at(i: Int): Int? = aligned[source[i].id].orEmpty().firstNotNullOfOrNull { indexOf[it] }

        val last = if (orNext) source.lastIndex else sourceIndex
        for (i in sourceIndex..last) at(i)?.let { return it }
        if (!orNext) return -1
        for (i in sourceIndex - 1 downTo 0) at(i)?.let { return it }
        return -1
    }

    /**
     * The share of [originalEditionId]'s verses that [translationEditionId]
     * has a counterpart for: by the library's alignment between them, else
     * by verse number. A translation of one homage line covers a few percent
     * of a sutra; a full translation nearly all of it.
     *
     * Measured once per pair a process. The translation's alignment and
     * verses are read from the reader's caches when already there but not
     * put in them: measuring a family's many translations would push out the
     * text being read, which would then load again.
     */
    suspend fun editionCoverage(originalEditionId: String, translationEditionId: String): Double =
        coverages.get("$originalEditionId>$translationEditionId") {
            val original = getEditionSegments(originalEditionId)
            if (original.isEmpty()) return@get 1.0
            val aligned = alignedIds(originalEditionId, translationEditionId, cache = false)
            val covered = if (aligned.isNotEmpty()) {
                original.count { aligned[it.id].orEmpty().isNotEmpty() }
            } else {
                val translation = segments.peek(translationEditionId)?.await() ?: fetchEditionSegments(translationEditionId)
                val numbers = segmentNumbers(translation).toSet()
                segmentNumbers(original).count { it in numbers }
            }
            covered.toDouble() / original.size
        }

    /**
     * Ids in [targetId] aligned to each segment of [sourceId]. The library
     * stores a pair one way round, so the reverse is read when that is it.
     * [cache] false reads an alignment already cached but fetches a missing
     * one without keeping it.
     */
    private suspend fun alignedIds(sourceId: String, targetId: String, cache: Boolean = true): Map<String, List<String>> {
        suspend fun alignment(from: String, to: String) =
            if (cache) getAlignment(from, to) else alignments.peek("$from>$to")?.await() ?: fetchAlignment(from, to)

        val forward = alignment(sourceId, targetId)
        if (forward.isNotEmpty()) return forward
        val inverted = LinkedHashMap<String, MutableList<String>>()
        for ((from, ids) in alignment(targetId, sourceId)) {
            for (id in ids) inverted.getOrPut(id) { mutableListOf() } += from
        }
        return inverted
    }

    /**
     * [verses] of [editionId] numbered as the reader shows them: with a
     * [primaryEditionId] aligned to it, only the verses with a counterpart
     * there, numbered like it; otherwise all, by [segmentNumbers].
     */
    private suspend fun numbered(
        editionId: String,
        primaryEditionId: String?,
        verses: List<LibrarySegment>,
    ): Pair<List<LibrarySegment>, List<Int>> {
        if (primaryEditionId != null && primaryEditionId != editionId) {
            alignedToPrimary(editionId, primaryEditionId, verses)?.let { return it }
        }
        return verses to segmentNumbers(verses)
    }

    /**
     * [verses] of [editionId] that have a counterpart in [primaryEditionId],
     * numbered like it (the first one when several). Null when the pair has
     * no alignment, or one naming none of the verses.
     */
    private suspend fun alignedToPrimary(
        editionId: String,
        primaryEditionId: String,
        verses: List<LibrarySegment>,
    ): Pair<List<LibrarySegment>, List<Int>>? {
        val counterparts = alignedIds(editionId, primaryEditionId)
        if (counterparts.isEmpty()) return null
        val primary = getEditionSegments(primaryEditionId)
        val primaryNumbers = segmentNumbers(primary)
        val numberOf = primary.withIndex().associate { (i, s) -> s.id to primaryNumbers[i] }
        val kept = mutableListOf<LibrarySegment>()
        val numbers = mutableListOf<Int>()
        for (verse in verses) {
            val number = counterparts[verse.id].orEmpty().mapNotNull { numberOf[it] }.minOrNull() ?: continue
            kept += verse
            numbers += number
        }
        return if (kept.isEmpty()) null else kept to numbers
    }

    /**
     * Related editions of [segmentId], sorted by work the way the website
     * does it (see [LibrarySegmentResources]). Segments of the open text are
     * dropped; each remaining edition becomes one card with its aligned
     * segments in reading order.
     */
    suspend fun loadSegmentResources(segmentId: String): LibrarySegmentResources = resources.get(segmentId) {
        val openTextId = textIdOfSegment(segmentId)
        val related = fetchAllPages({ offset -> remote.fetchRelatedSegments(segmentId, relatedPageSize, offset) }) { it.id }
        val usable = related.filter { it.textId != null && it.editionId != null && it.textId != openTextId }

        val textIds = buildSet {
            openTextId?.let(::add)
            usable.forEach { add(it.textId!!) }
        }
        val texts: MutableMap<String, LibraryText?> = coroutineScope {
            textIds.map { id -> async { id to tryGetText(id) } }.awaitAll()
        }.toMap(LinkedHashMap())
        val works: Map<String, String?> = coroutineScope {
            texts.entries.map { (id, text) -> async { id to text?.let { workId(it) } } }.awaitAll()
        }.toMap()
        // Originals reached only through a chain are cached; make them visible.
        for (workId in works.values.filterNotNull().toSet()) {
            if (texts[workId] == null) texts[workId] = tryGetText(workId)
        }

        val openWorkId = openTextId?.let { works[it] }
        val openWork = openWorkId?.let { texts[it] ?: tryGetText(it) }
        val rootWorkId = if (openWork != null && openWork.isCommentary) {
            tryGetText(openWork.commentaryOf!!)?.let { workId(it) }
        } else {
            null
        }

        // Cards, one per edition, in first-seen order.
        val byEdition = LinkedHashMap<String, MutableList<LibrarySegment>>()
        for (s in usable) byEdition.getOrPut(s.editionId!!) { mutableListOf() } += s
        val cards = byEdition.map { (editionId, list) ->
            val sorted = list.sortedBy { it.spanStart ?: 0 }
            LibraryRelatedEdition(editionId = editionId, text = texts[sorted.first().textId], segments = sorted)
        }

        val translations = mutableListOf<LibraryRelatedEdition>()
        val rootTexts = mutableListOf<LibraryRelatedEdition>()
        val commentaryCards = mutableListOf<LibraryRelatedEdition>()
        for (card in cards) {
            val text = card.text
            val workId = text?.let { works[it.id] }
            val work = workId?.let { texts[it] }
            when {
                text == null || workId == null -> translations += card
                workId == openWorkId -> translations += card
                rootWorkId != null && workId == rootWorkId -> rootTexts += card
                (work ?: text).isCommentary -> commentaryCards += card
                else -> translations += card
            }
        }

        LibrarySegmentResources(
            translations = translations,
            commentaries = nestCommentaryTranslations(commentaryCards, works),
            rootTexts = rootTexts,
            hasRootWork = rootWorkId != null,
        )
    }

    /** Text of [segmentId]: from an edition already in memory (the reader loaded it), else from the segment itself. Null when it cannot be known. */
    private suspend fun textIdOfSegment(segmentId: String): String? {
        for ((editionId, load) in segments.entries()) {
            val verses = try {
                load.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (verses.any { it.id == segmentId }) return tryGetEdition(editionId)?.textId
        }
        return try {
            val segment = getSegment(segmentId)
            segment.textId ?: segment.editionId?.let { tryGetEdition(it)?.textId }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun tryGetText(id: String): LibraryText? = orNull { getText(id) }

    private suspend fun tryGetEdition(id: String): LibraryEdition? = orNull { getEdition(id) }

    /** The original at the top of [text]'s translation chain: its work. */
    private suspend fun workId(text: LibraryText): String = translationChain(text, maxLength = MAX_WORK_STEPS + 1).last().id

    /** The segments of a related edition sliced from one content fetch, plus the edition's source when available. */
    suspend fun loadEditionContent(edition: LibraryRelatedEdition): LibraryEditionContent = coroutineScope {
        val spanned = edition.segments.filter { it.lines.isNotEmpty() }
        if (spanned.isEmpty()) return@coroutineScope LibraryEditionContent(edition.segments.map { emptyList() })
        val source = async { tryGetEdition(edition.editionId)?.source }
        val spanStart = spanned.minOf { it.spanStart!! }
        val spanEnd = spanned.maxOf { it.spanEnd!! }
        val content = remote.fetchEditionContent(edition.editionId, spanStart, spanEnd)
        val lines = withContext(compute) {
            val runes = libraryContentRunes(content)
            edition.segments.map { sliceLibraryRunesLines(runes, it.lines, spanStart) }
        }
        LibraryEditionContent(lines, source.await())
    }

    /** A related segment's lines plus its edition's source, when available. */
    suspend fun loadResourceContent(segment: LibrarySegment): LibraryResourceContent = coroutineScope {
        val source = async { segment.editionId?.let { tryGetEdition(it)?.source } }
        val content = remote.fetchSegmentContent(segment.id)
        LibraryResourceContent(sliceLibraryLines(content, segment.lines, segment.spanStart ?: 0), source.await())
    }

    /** Stops on a page with nothing new, and after [maxPages], so a server that keeps saying `has_more` without advancing cannot loop it. */
    private suspend fun <T> fetchAllPages(fetchPage: suspend (offset: Int) -> LibraryPage<T>, keyOf: (T) -> String): List<T> {
        val items = mutableListOf<T>()
        val seen = mutableSetOf<String>()
        var offset = 0
        repeat(maxPages) {
            val page = fetchPage(offset)
            val fresh = page.items.filter { seen.add(keyOf(it)) }
            items += fresh
            if (!page.hasMore || fresh.isEmpty()) return items
            offset += page.items.size
        }
        return items
    }

    /**
     * Shared loads by key, as Flutter's `_memo`: callers asking at once share
     * one load, a failed load is dropped so the next caller retries, and with
     * [capacity] the least recently used entries are evicted beyond it.
     */
    private inner class Memo<T>(private val capacity: Int? = null) {
        /** In use order: the first key is the least recently used. */
        private val loads = LinkedHashMap<String, Deferred<T>>()

        suspend fun get(key: String, load: suspend () -> T): T {
            val deferred = synchronized(loads) {
                loads.remove(key)?.also { loads[key] = it } ?: scope.async { load() }.also { started ->
                    loads[key] = started
                    started.invokeOnCompletion { error ->
                        if (error != null) synchronized(loads) { if (loads[key] === started) loads.remove(key) }
                    }
                    if (capacity != null) {
                        val keys = loads.keys.iterator()
                        while (loads.size > capacity && keys.hasNext()) {
                            keys.next()
                            keys.remove()
                        }
                    }
                }
            }
            return deferred.await()
        }

        /** The load for [key] when one is in memory; does not count as a use. */
        fun peek(key: String): Deferred<T>? = synchronized(loads) { loads[key] }

        fun entries(): List<Pair<String, Deferred<T>>> = synchronized(loads) { loads.map { (k, v) -> k to v } }
    }

    companion object {
        private const val TRANSLITERATION_LINES_CACHE_SIZE = 4
        private const val MAX_FAMILY_SIZE = 500
        private const val MAX_CHAIN_LENGTH = 10

        /** Bound on `translation_of` hops when resolving a text's work. */
        private const val MAX_WORK_STEPS = 5

        /** Numeric references when unique across the edition, else positions. */
        fun segmentNumbers(segments: List<LibrarySegment>): List<Int> {
            val numbers = mutableListOf<Int>()
            val seen = mutableSetOf<Int>()
            for (segment in segments) {
                val number = segment.reference.toIntOrNull()
                if (number == null || number <= 0 || !seen.add(number)) return List(segments.size) { it + 1 }
                numbers += number
            }
            return numbers
        }

        /** Translations of a commentary go under that commentary's card, grouped by work. A translation whose original is not itself related stays a card. */
        private fun nestCommentaryTranslations(cards: List<LibraryRelatedEdition>, works: Map<String, String?>): List<LibraryRelatedEdition> {
            val byWork = LinkedHashMap<String, MutableList<LibraryRelatedEdition>>()
            for (card in cards) byWork.getOrPut(works[card.textId] ?: card.textId) { mutableListOf() } += card
            return byWork.flatMap { (work, group) ->
                val originals = group.filter { it.textId == work }
                if (originals.isEmpty()) {
                    group
                } else {
                    listOf(originals.first().withTranslations(group.filter { it.textId != work })) + originals.drop(1)
                }
            }
        }

        /**
         * For each verse, the marks that fall inside it. [marks] are sorted by
         * start but may overlap or nest, so [reach] holds how far the marks up
         * to each one reach: a long mark that starts early is not missed.
         */
        private fun marksIndex(marks: List<LibraryLineSpan>): (LibrarySegment) -> List<LibraryLineSpan> {
            val reach = IntArray(marks.size)
            for (i in marks.indices) reach[i] = if (i == 0) marks[i].end else maxOf(reach[i - 1], marks[i].end)
            return { verse ->
                val from = verse.spanStart!!
                val to = verse.spanEnd!!
                // The marks that start before [to] ...
                var low = 0
                var high = marks.size
                while (low < high) {
                    val middle = (low + high) ushr 1
                    if (marks[middle].start < to) low = middle + 1 else high = middle
                }
                // ... from the first one that, with those before it, reaches
                // past [from]; of those, the ones that end inside the verse.
                var first = 0
                high = low
                while (first < high) {
                    val middle = (first + high) ushr 1
                    if (reach[middle] > from) high = middle else first = middle + 1
                }
                (first until low).map { marks[it] }.filter { it.end > from }
            }
        }

        private suspend fun <T> emptyIfNotFound(load: suspend () -> List<T>): List<T> = try {
            load()
        } catch (e: NotFoundException) {
            emptyList()
        }

        private suspend fun <T> orNull(load: suspend () -> T): T? = try {
            load()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
