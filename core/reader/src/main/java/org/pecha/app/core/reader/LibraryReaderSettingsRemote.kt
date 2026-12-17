package org.pecha.app.core.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.pecha.app.core.library.LibraryRepository
import org.pecha.app.core.library.LibraryText

/** The share of the original's verses a translation edition must have a counterpart for to be offered; a homage line alone leads to a near-empty page. */
const val READER_TRANSLATION_COVERAGE = 0.8

/** How many translation languages are measured against the original at once. */
const val READER_COVERAGE_CHECKS_AT_ONCE = 3

/** Languages, scripts and versions behind the reader's Languages sheet. Throws. Flutter `ReaderSettingsRemoteDatasource`. */
interface ReaderSettingsRemote {
    suspend fun fetchLanguages(textId: String): ReaderLanguagesResponse

    suspend fun fetchScripts(textId: String, language: String): ReaderScriptsResponse

    suspend fun fetchVersions(textId: String, language: String): ReaderVersionsResponse

    suspend fun fetchVersionInfo(versionId: String): ReaderVersionDetail

    /** The transliterations stored for the edition [textId]; empty when it has none, and the original is then shown through the on-phone scripts. */
    suspend fun fetchTransliterations(textId: String): List<StoredTransliteration>

    /** The lines of [transliterationId] for each verse of the edition [textId], as HTML by the verse's segment id; a verse with no line has no entry. */
    suspend fun fetchTransliterationLines(textId: String, transliterationId: String): Map<String, String>
}

/**
 * Reader languages and versions from the library. The reader's text id is an
 * edition id; versions are the editions of the root text and its
 * translations. A translation edition that covers too little of the original
 * ([READER_TRANSLATION_COVERAGE]) is not offered as a version, and a language
 * with none that covers it is not offered as a translation. Ported from
 * Flutter `library/data/adapters/library_reader_settings_remote_datasource.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */
class LibraryReaderSettingsRemote(private val library: LibraryRepository) : ReaderSettingsRemote {
    override suspend fun fetchLanguages(textId: String): ReaderLanguagesResponse {
        val edition = library.resolveEdition(textId)
        val text = library.getText(edition.textId)
        val family = library.getTextFamily(text.id)
        val names = try {
            library.getLanguageNames()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyMap()
        }

        val measuredAgainst = originalEditionId(family, edition.id)
        val counts = LinkedHashMap<String, Int>()
        for (member in family) {
            if (member.editions.isEmpty()) continue
            counts[member.language] = (counts[member.language] ?: 0) + member.editions.size
        }
        // A language counts as a translation when one of its editions covers
        // the original. Only whether a language has one is read, so each stops
        // at its first, and a few are measured at a time: a family can hold
        // dozens of translations, each a download.
        val translations = LinkedHashMap<String, MutableList<String>>()
        for (member in family) {
            if (isRoot(member)) continue
            translations.getOrPut(member.language) { mutableListOf() } += member.editions
        }
        val translationCounts = HashMap<String, Int>()
        val lock = Mutex()
        forEachLimited(translations.entries.toList(), READER_COVERAGE_CHECKS_AT_ONCE) { (language, editions) ->
            for (editionId in editions) {
                if (editionId == edition.id || covers(measuredAgainst, editionId)) {
                    lock.withLock { translationCounts[language] = editions.size }
                    return@forEachLimited
                }
            }
        }
        val codes = counts.keys.sorted().toMutableList()
        // The original's language leads: the text a translation was made from.
        val original = family.firstOrNull { it.id == text.translationOf } ?: text
        if (codes.remove(original.language)) codes.add(0, original.language)

        return ReaderLanguagesResponse(
            textId = textId,
            title = text.displayTitle,
            availableLanguages = codes.map { code ->
                ReaderLanguageOption(code = code, label = label(names, code), versionCount = counts.getValue(code), translationCount = translationCounts[code] ?: 0)
            },
        )
    }

    /** Scripts come from the on-device transliteration, not the library. */
    override suspend fun fetchScripts(textId: String, language: String) = ReaderScriptsResponse(textId, language, emptyList())

    /** The opened edition comes first, so it stays the default for its language. */
    override suspend fun fetchVersions(textId: String, language: String): ReaderVersionsResponse {
        val edition = library.resolveEdition(textId)
        val family = library.getTextFamily(edition.textId)
        val byId = family.associateBy { it.id }
        val measuredAgainst = originalEditionId(family, edition.id)
        val versions = mutableListOf<ReaderVersionDetail>()
        for (member in family) {
            if (member.language != language) continue
            for (editionId in member.editions) {
                // The edition opened is always offered; another translation only when it covers the original.
                if (editionId != edition.id && !isRoot(member) && !covers(measuredAgainst, editionId)) continue
                val version = version(member, editionId = editionId, parentId = byId[member.translationOf]?.primaryEditionId)
                if (editionId == edition.id) versions.add(0, version) else versions += version
            }
        }
        return ReaderVersionsResponse(textId = textId, language = language, availableVersions = versions)
    }

    override suspend fun fetchVersionInfo(versionId: String): ReaderVersionDetail {
        val edition = library.resolveEdition(versionId)
        val text = library.getText(edition.textId)
        return version(text, editionId = edition.id, parentId = rootEditionId(text), sourceLink = edition.source)
    }

    override suspend fun fetchTransliterations(textId: String): List<StoredTransliteration> =
        library.getTransliterations(textId).map { edition ->
            StoredTransliteration.fromLibrary(
                editionId = edition.id,
                script = edition.script,
                phoneticsFor = edition.phoneticsFor,
                source = edition.source,
                stale = edition.transliterationOf?.stale ?: false,
            )
        }

    override suspend fun fetchTransliterationLines(textId: String, transliterationId: String): Map<String, String> =
        library.getTransliterationLines(library.resolveEdition(textId).id, transliterationId)

    /** Whether translation [editionId] covers enough of [original]. One that cannot be measured (a failed request) is offered rather than hidden. */
    private suspend fun covers(original: String, editionId: String): Boolean {
        if (editionId == original) return true
        return try {
            library.editionCoverage(original, editionId) >= READER_TRANSLATION_COVERAGE
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            true
        }
    }

    /** The edition of the text [text] translates, else null: reader ids are edition ids, so `translation_of` (a text id) is mapped across. */
    private suspend fun rootEditionId(text: LibraryText): String? =
        text.translationOf?.takeIf { text.isTranslation }?.let { library.getText(it).primaryEditionId }

    private companion object {
        fun isRoot(text: LibraryText) = !text.isTranslation && !text.isCommentary

        /** The edition translations are measured against: the root text's, which the family lists first, else the one the reader opened. */
        fun originalEditionId(family: List<LibraryText>, opened: String): String =
            family.firstOrNull(::isRoot)?.let { it.primaryEditionId ?: opened } ?: opened

        /** Runs [run] on each of [items], at most [limit] at once. */
        suspend fun <T> forEachLimited(items: List<T>, limit: Int, run: suspend (T) -> Unit) = coroutineScope {
            val queue = items.iterator()
            val lock = Mutex()
            repeat(limit) {
                launch {
                    while (true) {
                        val item = lock.withLock { if (queue.hasNext()) queue.next() else null } ?: break
                        run(item)
                    }
                }
            }
        }

        /** [parentId] is the edition of the text a translation was made from, so the reader can open it as the Translation layer of its original. */
        fun version(text: LibraryText, editionId: String, parentId: String?, sourceLink: String? = null) = ReaderVersionDetail(
            id = editionId,
            title = text.displayTitle,
            language = text.language,
            parentId = parentId,
            license = text.license,
            sourceLink = sourceLink,
            isRoot = isRoot(text),
        )

        fun label(names: Map<String, String>, code: String): String {
            val name = names[code]
            if (name.isNullOrEmpty()) return code
            return name.replaceFirstChar { it.uppercaseChar() }
        }
    }
}
