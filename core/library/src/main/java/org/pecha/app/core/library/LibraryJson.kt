package org.pecha.app.core.library

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects

/*
 * Lenient reads for library API payloads. Ported from Flutter
 * `library/data/models/library_json.dart` (WeBuddhist-app 19a2d0e2a).
 */

/** The string items of an array field; other items are skipped. Empty when missing. */
internal fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

/** A `{language: text}` field; entries whose value is not a string are skipped. Empty when missing. */
internal fun JsonObject.stringMap(key: String): Map<String, String> =
    (this[key] as? JsonObject).orEmpty().mapNotNull { (k, v) ->
        (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content }
    }.toMap()

/** A field that may be a string or a number, as its text (Dart `json[key]?.toString()`). */
internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

/**
 * The value for [language] (compared on the main tag, so `zh` matches
 * `zh-Hant`), else English, else the first one, else empty.
 */
fun pickLocalized(values: Map<String, String>, language: String?): String {
    fun main(code: String) = code.lowercase().split('-', '_').first()
    val wanted = language?.let(::main).orEmpty()
    if (wanted.isNotEmpty()) {
        values.entries.firstOrNull { main(it.key) == wanted && it.value.isNotBlank() }?.let { return it.value.trim() }
    }
    values["en"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    return values.values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}

/** One page of a paged library list. */
interface LibraryPage<T> {
    val items: List<T>
    val hasMore: Boolean
}

/** Reads `{items, has_more, offset, limit}`; items that do not parse are dropped. */
internal fun <T : Any> JsonObject.page(item: (JsonObject) -> T?): PageFields<T> {
    val raw = objects("items")
    return PageFields(
        items = raw.mapNotNull(item),
        hasMore = bool("has_more") ?: false,
        offset = int("offset") ?: 0,
        limit = int("limit") ?: (this["items"] as? JsonArray)?.size ?: 0,
    )
}

internal data class PageFields<T>(val items: List<T>, val hasMore: Boolean, val offset: Int, val limit: Int)
