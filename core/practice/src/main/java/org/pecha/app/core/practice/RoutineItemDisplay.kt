package org.pecha.app.core.practice

import org.pecha.app.core.l10n.WbStrings

/*
 * Labels for routine items and blocks. Ported from Flutter
 * `practice/data/utils/routine_item_display.dart` (WeBuddhist-app d3a07e671).
 */

/** A timer is named from its duration ("10 min session"), so a stored title never fixes its language. */
fun routineItemDisplayTitle(item: RoutineItem, strings: WbStrings): String {
    if (item.type == RoutineItemType.TIMER) {
        val durationMs = item.durationMs
        if (durationMs != null && durationMs > 0) return strings.timer_minute_session(durationMs / 60_000)
    }
    return item.title
}

/**
 * The block's title: the user's, else its first item with a label, plus
 * "+N more" for the other items. Null when it has no title and no item has
 * a label.
 */
fun routineBlockDisplayTitle(block: RoutineBlock, strings: WbStrings): String? {
    block.title?.trim()?.ifEmpty { null }?.let { return it }
    val first = block.items.asSequence()
        .map { routineItemDisplayTitle(it, strings).trim() }
        .firstOrNull { it.isNotEmpty() }
        ?: return null
    val remaining = block.items.size - 1
    return if (remaining == 0) first else strings.routine_block_default_title(first, remaining)
}
