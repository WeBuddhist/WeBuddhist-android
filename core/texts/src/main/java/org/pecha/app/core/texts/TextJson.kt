package org.pecha.app.core.texts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/* Lenient reads shared by the texts models. */

/** A `{code: text}` field; entries whose value is not a string are skipped. Empty when missing. */
internal fun JsonObject.stringMap(key: String): Map<String, String> =
    (this[key] as? JsonObject).orEmpty().mapNotNull { (k, v) ->
        (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content }
    }.toMap()

/** The string items of an array field, or null when the field is not an array (Dart `(json[k] as List?)?.cast<String>()`). */
internal fun JsonObject.stringListOrNull(key: String): List<String>? =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

internal fun stringsJson(values: List<String>): JsonArray = JsonArray(values.map(::JsonPrimitive))

internal fun mapJson(values: Map<String, String>): JsonObject = JsonObject(values.mapValues { JsonPrimitive(it.value) })

/** The title in [language] whatever its case, never an empty one; else null. */
internal fun Map<String, String>.titleIn(language: String): String? {
    val code = language.trim().lowercase()
    return entries.firstOrNull { it.key.trim().lowercase() == code && it.value.isNotEmpty() }?.value
}
