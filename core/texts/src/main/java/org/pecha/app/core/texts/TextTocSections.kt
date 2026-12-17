package org.pecha.app.core.texts

import org.pecha.app.core.library.LibraryReaderSegment
import org.pecha.app.core.library.LibraryTocSection

/*
 * Ported from Flutter `library/domain/library_toc_sections.dart`
 * (`buildTocSections`) (WeBuddhist-app 19a2d0e2a). Its other half,
 * `buildTocOutline`, is in `:core:library`.
 */

/**
 * Nests [segments] under the [toc] headings whose spans hold them, in reading
 * order. Headings with nothing on this page are left out; runs outside every
 * heading get a titleless section whose id is the same on every page.
 */
fun buildTocSections(
    toc: List<LibraryTocSection>,
    segments: List<LibraryReaderSegment>,
    toSegment: (LibraryReaderSegment) -> Segment,
    language: String,
    rootId: String,
): List<Section> = build(toc, segments, toSegment, language, gapPrefix = rootId, parentId = null)

private fun build(
    toc: List<LibraryTocSection>,
    segments: List<LibraryReaderSegment>,
    toSegment: (LibraryReaderSegment) -> Segment,
    language: String,
    gapPrefix: String,
    parentId: String?,
): List<Section> {
    val result = mutableListOf<Section>()
    var start = 0
    while (start < segments.size) {
        val index = headingIndex(toc, segments[start])
        var end = start + 1
        while (end < segments.size && headingIndex(toc, segments[end]) == index) end++
        val run = segments.subList(start, end)
        start = end

        if (index < 0) {
            // Numbered by the headings before it, so every page names it alike.
            val preceding = toc.count { it.spanStart <= run.first().spanStart }
            result += Section(
                id = "$gapPrefix/gap/$preceding",
                sectionNumber = 0,
                parentId = parentId,
                segments = run.map(toSegment),
            )
            continue
        }

        val heading = toc[index]
        val nested = heading.subsections.isNotEmpty()
        result += Section(
            id = heading.id,
            title = heading.titleFor(language),
            titles = heading.title,
            sectionNumber = index + 1,
            parentId = parentId,
            segments = if (nested) emptyList() else run.map(toSegment),
            sections = if (nested) build(heading.subsections, run, toSegment, language, gapPrefix = heading.id, parentId = heading.id) else emptyList(),
        )
    }
    return result
}

private fun headingIndex(toc: List<LibraryTocSection>, segment: LibraryReaderSegment): Int =
    toc.indexOfFirst { segment.spanStart in it }
