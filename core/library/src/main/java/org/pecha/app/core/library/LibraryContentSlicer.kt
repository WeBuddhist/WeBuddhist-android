package org.pecha.app.core.library

/*
 * Cutting an edition's content into lines. The library counts spans in code
 * points, not UTF-16 units, so content is decoded to code points first.
 * Ported from Flutter `library/domain/library_content_slicer.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */

/** Class the reader styles yigchung (small text) runs with. */
const val LIBRARY_YIGCHUNG_CLASS = "yigchung"

/** [content] as the code points spans count in. Taken once for a text that many verses are cut from. */
fun libraryContentRunes(content: String): IntArray {
    // Not `String.codePoints()`: that needs API 24, and minSdk is 23.
    val runes = IntArray(content.codePointCount(0, content.length))
    var index = 0
    var i = 0
    while (index < content.length) {
        val codePoint = content.codePointAt(index)
        runes[i++] = codePoint
        index += Character.charCount(codePoint)
    }
    return runes
}

/** Code-point slices of [content]; spans start at [spanStart], end exclusive. */
fun sliceLibraryLines(content: String, lines: List<LibraryLineSpan>, spanStart: Int = 0): List<String> =
    if (lines.isEmpty()) emptyList() else sliceLibraryRunesLines(libraryContentRunes(content), lines, spanStart)

/** [sliceLibraryLines] over content already decoded by [libraryContentRunes]. */
fun sliceLibraryRunesLines(runes: IntArray, lines: List<LibraryLineSpan>, spanStart: Int = 0): List<String> =
    lines.map { line ->
        val start = (line.start - spanStart).coerceIn(0, runes.size)
        val end = (line.end - spanStart).coerceIn(start, runes.size)
        runes.text(start, end).trim()
    }

/**
 * The same lines as one escaped HTML block (blank lines dropped, `<br>`
 * between the rest), with the parts inside [yigchungs] wrapped in a
 * `<span class="yigchung">`. Span ends are exclusive; [yigchungs] must be
 * sorted by start.
 */
fun sliceLibraryHtml(
    content: String,
    lines: List<LibraryLineSpan>,
    spanStart: Int = 0,
    yigchungs: List<LibraryLineSpan> = emptyList(),
): String = if (lines.isEmpty()) "" else sliceLibraryRunesHtml(libraryContentRunes(content), lines, spanStart, yigchungs)

/** [sliceLibraryHtml] over content already decoded by [libraryContentRunes]. */
fun sliceLibraryRunesHtml(
    runes: IntArray,
    lines: List<LibraryLineSpan>,
    spanStart: Int = 0,
    yigchungs: List<LibraryLineSpan> = emptyList(),
): String = lines.mapNotNull { line ->
    var start = (line.start - spanStart).coerceIn(0, runes.size)
    var end = (line.end - spanStart).coerceIn(start, runes.size)
    // Trim like [sliceLibraryLines]; whitespace is always one code point.
    val raw = runes.text(start, end)
    start += raw.length - raw.trimStart().length
    end -= raw.length - raw.trimEnd().length
    if (start >= end) null else lineHtml(runes, start, end, spanStart, yigchungs)
}.joinToString("<br>")

private fun lineHtml(runes: IntArray, start: Int, end: Int, spanStart: Int, marks: List<LibraryLineSpan>): String = buildString {
    var cursor = start
    for (mark in marks) {
        if (mark.start - spanStart >= end) break
        val from = (mark.start - spanStart).coerceIn(cursor, end)
        val to = (mark.end - spanStart).coerceIn(from, end)
        if (from >= to) continue
        append(runes.escaped(cursor, from))
        append("<span class=\"$LIBRARY_YIGCHUNG_CLASS\">")
        append(runes.escaped(from, to))
        append("</span>")
        cursor = to
    }
    append(runes.escaped(cursor, end))
}

private fun IntArray.text(start: Int, end: Int): String = String(this, start, end - start)

private fun IntArray.escaped(start: Int, end: Int): String = if (start >= end) "" else escapeHtmlElement(text(start, end))
