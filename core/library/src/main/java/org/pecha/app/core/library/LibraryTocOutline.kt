package org.pecha.app.core.library

/*
 * A table of contents placed on an edition's verses. Ported from Flutter
 * `library/domain/library_toc_sections.dart` `buildTocOutline`
 * (WeBuddhist-app 19a2d0e2a). Its `buildTocSections` makes the reader's
 * sections, so it lives with them in `:core:texts`.
 */

/** A verse as the outline places headings on it: where it starts in the edition and the number the reader gives it. */
data class LibraryOutlineVerse(val id: String, val spanStart: Int, val number: Int)

/**
 * Every heading of [toc] that holds a verse, in reading order, with the
 * first and last of [verses] it holds. [verses] are in reading order, so by
 * where they start. Headings holding none are left out, with their
 * subheadings.
 */
fun buildTocOutline(toc: List<LibraryTocSection>, verses: List<LibraryOutlineVerse>): List<LibraryOutlineEntry> {
    val entries = mutableListOf<LibraryOutlineEntry>()

    // The first verse starting at or after [offset].
    fun firstFrom(offset: Int): Int {
        var low = 0
        var high = verses.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (verses[middle].spanStart < offset) low = middle + 1 else high = middle
        }
        return low
    }

    fun walk(headings: List<LibraryTocSection>, depth: Int, parentId: String?) {
        for (heading in headings) {
            val first = firstFrom(heading.spanStart)
            if (first >= verses.size || verses[first].spanStart >= heading.spanEnd) continue
            var low = verses[first].number
            var high = low
            var i = first
            while (i < verses.size && verses[i].spanStart < heading.spanEnd) {
                low = minOf(low, verses[i].number)
                high = maxOf(high, verses[i].number)
                i++
            }
            entries += LibraryOutlineEntry(
                id = heading.id,
                parentId = parentId,
                depth = depth,
                title = heading.title,
                segmentId = verses[first].id,
                number = low,
                endNumber = high,
                opensText = first == 0,
            )
            walk(heading.subsections, depth + 1, heading.id)
        }
    }

    walk(toc, 0, null)
    return entries
}
