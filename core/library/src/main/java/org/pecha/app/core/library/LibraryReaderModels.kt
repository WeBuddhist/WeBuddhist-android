package org.pecha.app.core.library

/*
 * What the library repository composes for the reader and its panels.
 * Ported from Flutter `library/data/models/library_reader_models.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */

/** Escapes `&`, `<` and `>`, as Dart's `HtmlEscape(HtmlEscapeMode.element)`. */
internal fun escapeHtmlElement(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** Plain lines as one HTML block for the reader; blank lines dropped. */
fun libraryLinesToHtml(lines: List<String>): String =
    lines.filter { it.isNotEmpty() }.joinToString("<br>", transform = ::escapeHtmlElement)

/**
 * A segment with its lines cut from the content and its reader number.
 * [spanStart] and [spanEnd] place it in the edition for the table of contents.
 * [html] carries the lines with yigchung marks; without one given they are plain.
 */
data class LibraryReaderSegment(
    val id: String,
    val reference: String,
    val type: String,
    val number: Int,
    val lines: List<String>,
    val spanStart: Int,
    val spanEnd: Int,
    private val markedHtml: String? = null,
) {
    val html: String get() = markedHtml ?: libraryLinesToHtml(lines)
}

/** One page of an edition; [currentPosition] is 1-based like the old API. */
data class LibraryContentWindow(
    val editionId: String,
    val segments: List<LibraryReaderSegment>,
    val currentPosition: Int,
    /**
     * Position of the window's last segment; equals [totalSegments] once the
     * window reaches the end, which [currentPosition] alone cannot show.
     */
    val lastPosition: Int,
    val totalSegments: Int,
    /**
     * True when the page opened without its yigchung marks (they were slow or
     * failed), so the reader fetches it again when it can.
     */
    val isPartial: Boolean = false,
)

enum class LibraryResourceKind { TRANSLATION, COMMENTARY, ROOT_TEXT }

/**
 * One edition aligned to the open segment: its text, its aligned segments in
 * reading order, and (for a commentary) the editions that translate it.
 */
data class LibraryRelatedEdition(
    val editionId: String,
    val text: LibraryText?,
    val segments: List<LibrarySegment>,
    val translations: List<LibraryRelatedEdition> = emptyList(),
) {
    val textId: String get() = text?.id ?: segments.firstOrNull()?.textId.orEmpty()

    val language: String get() = text?.language.orEmpty()

    val title: String get() = text?.displayTitle.orEmpty()

    fun withTranslations(value: List<LibraryRelatedEdition>) = copy(translations = value)
}

/**
 * Related editions of a segment sorted the way the website does it: by the
 * work each text belongs to. [rootTexts] is only ever filled when the open
 * text is a commentary or a translation of one ([hasRootWork]).
 */
data class LibrarySegmentResources(
    val translations: List<LibraryRelatedEdition>,
    val commentaries: List<LibraryRelatedEdition>,
    val rootTexts: List<LibraryRelatedEdition>,
    val hasRootWork: Boolean,
) {
    /** Commentary editions including those nested under their original. */
    val commentaryEditionCount: Int get() = count(commentaries)

    fun of(kind: LibraryResourceKind): List<LibraryRelatedEdition> = when (kind) {
        LibraryResourceKind.TRANSLATION -> translations
        LibraryResourceKind.COMMENTARY -> commentaries
        LibraryResourceKind.ROOT_TEXT -> rootTexts
    }

    private fun count(cards: List<LibraryRelatedEdition>): Int = cards.sumOf { 1 + count(it.translations) }
}

/** Lines of every segment of a related edition, plus the edition's source. */
data class LibraryEditionContent(val segmentLines: List<List<String>>, val source: String? = null) {
    val htmls: List<String> get() = segmentLines.map(::libraryLinesToHtml)
}

/** A related segment's lines plus the source of the edition it comes from. */
data class LibraryResourceContent(val lines: List<String>, val source: String? = null) {
    val html: String get() = libraryLinesToHtml(lines)
}
