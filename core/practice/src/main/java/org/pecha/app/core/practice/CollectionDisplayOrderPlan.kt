package org.pecha.app.core.practice

/*
 * `display_order` writes for a personal chant book. Ported from Flutter
 * `practice/data/utils/collection_display_order_plan.dart` (WeBuddhist-app
 * d3a07e671). The API sorts a book's chants by a fractional
 * `display_order`, unique among its active chants, and changes one chant
 * per call (`PATCH .../items/{itemId}`).
 */

/**
 * The new `display_order` of every key in [orderedKeys] that has to change
 * for the server to sort the book in exactly that order.
 *
 * [currentOrders] holds each key's server value once removals and additions
 * are saved; [reservedOrders] are values other active chants still hold.
 * - The longest run already in increasing order keeps its values, so the
 *   fewest writes are sent.
 * - No returned value equals a current, reserved or other returned value, so
 *   the writes can go one at a time, in any order, without a clash.
 * - When a gap is too narrow to fit a chant between its neighbours, every
 *   chant is renumbered with whole numbers above the current maximum.
 *
 * @throws IllegalArgumentException when a key has no current order.
 */
fun planDisplayOrderUpdates(
    orderedKeys: List<String>,
    currentOrders: Map<String, Double>,
    reservedOrders: Collection<Double> = emptyList(),
): Map<String, Double> {
    val values = orderedKeys.map { key -> requireNotNull(currentOrders[key]) { "$key has no current display_order" } }
    if (values.size < 2) return emptyMap()
    val taken = values.toSet() + reservedOrders
    val orders = placeAroundKept(values, longestIncreasingSubsequence(values), taken) ?: renumberAbove(values.size, taken)
    return buildMap {
        orderedKeys.forEachIndexed { i, key -> if (orders[i] != values[i]) put(key, orders[i]) }
    }
}

/** Indices of a longest strictly increasing subsequence. */
private fun longestIncreasingSubsequence(values: List<Double>): Set<Int> {
    val lengths = IntArray(values.size) { 1 }
    val previous = IntArray(values.size) { -1 }
    var end = 0
    for (i in values.indices) {
        for (j in 0 until i) {
            if (values[j] < values[i] && lengths[j] + 1 > lengths[i]) {
                lengths[i] = lengths[j] + 1
                previous[i] = j
            }
        }
        if (lengths[i] > lengths[end]) end = i
    }
    return buildSet {
        var i = end
        while (i != -1) {
            add(i)
            i = previous[i]
        }
    }
}

/** Every item outside [kept] gets a value between its kept neighbours; null when a gap is too narrow. */
private fun placeAroundKept(values: List<Double>, kept: Set<Int>, taken: Set<Double>): List<Double>? {
    val orders = values.toMutableList()
    var index = 0
    while (index < values.size) {
        if (index in kept) {
            index++
            continue
        }
        val start = index
        while (index < values.size && index !in kept) index++
        // Runs are maximal, so both neighbours (when present) are kept items.
        val slots = slotsBetween(
            lower = if (start > 0) values[start - 1] else null,
            upper = if (index < values.size) values[index] else null,
            count = index - start,
            taken = taken,
        ) ?: return null
        for (k in slots.indices) orders[start + k] = slots[k]
    }
    return orders
}

/** [count] increasing values strictly between the bounds, not [taken]; a missing bound is that end of the list. */
private fun slotsBetween(lower: Double?, upper: Double?, count: Int, taken: Set<Double>): List<Double>? = when {
    lower != null && upper != null -> divide(lower, upper, count, taken)
    lower != null -> stepAway(lower, 1, count, taken)
    else -> stepAway(upper!!, -1, count, taken)?.reversed()
}

/** Whole steps from [from], skipping [taken]; null once a step no longer changes the number. */
private fun stepAway(from: Double, direction: Int, count: Int, taken: Set<Double>): List<Double>? {
    val slots = mutableListOf<Double>()
    var candidate = from
    while (slots.size < count) {
        val next = candidate + direction
        if (next == candidate) return null
        candidate = next
        if (candidate !in taken) slots += candidate
    }
    return slots
}

/** [count] values spread evenly in (lower, upper), skipping [taken]; null once doubles cannot hold that many. */
private fun divide(lower: Double, upper: Double, count: Int, taken: Set<Double>): List<Double>? {
    // Each taken value in the gap blocks at most one grid point.
    val blockers = taken.count { it > lower && it < upper }
    for (divisions in count + 1..count + 1 + blockers) {
        val free = mutableListOf<Double>()
        var previous = lower
        for (step in 1 until divisions) {
            val point = lower + (upper - lower) * step / divisions
            if (point <= previous || point >= upper) return null
            previous = point
            if (point !in taken) free += point
        }
        if (free.size >= count) {
            // Spread the picks across the gap rather than bunching them.
            return (1..count).map { pick -> free[pick * (free.size + 1) / (count + 1) - 1] }
        }
    }
    return null
}

/** Whole numbers above every taken value, in list order: unique however the writes interleave. */
private fun renumberAbove(count: Int, taken: Set<Double>): List<Double> {
    val highest = taken.max()
    val first = Math.floor(highest) + 1
    check(first > highest && first + count != first + count - 1) { "display_order values are too large to renumber" }
    return List(count) { first + it }
}
